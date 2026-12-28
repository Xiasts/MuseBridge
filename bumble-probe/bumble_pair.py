"""Muse Windows Direct BLE Pairing via Google Bumble (WinUSB HCI).

Zero PC rename, zero reboot, full control over LocalName ("MG-win"),
ManufacturerData (0xFFFF + 0x00), and ATT MTU cap (256) to bypass the
Android 14+ Muse App 517->514 byte write bug.
"""

from __future__ import annotations

import asyncio
import base64
import datetime
import hashlib
import json
import os
import secrets
import struct
import sys
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any

# Ensure bundled libusb-1.0.dll from libusb_package is discoverable by usb1 on Windows.
try:
    import libusb_package

    _libusb_dir = str(Path(libusb_package.get_library_path()).parent)
    os.environ["PATH"] = _libusb_dir + os.pathsep + os.environ.get("PATH", "")
    if hasattr(os, "add_dll_directory"):
        os.add_dll_directory(_libusb_dir)
except Exception:
    pass

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives.kdf.hkdf import HKDF, HKDFExpand

SERVICE_UUID = "7fdd3d1c-38ea-46cf-8b46-314ecf5f240c"
RX_UUID = "4d593029-28a2-4a6e-a1f0-3c2d5e8f9b01"
TX_UUID = "d75dc4ca-7b2b-4e9c-8f0a-1d2e3f4a5b6c"

DEFAULT_API_BASE = "https://api.muse.ai"
DEFAULT_NOISE_HOST = "hatch.metaaivm.com"
ALLOWED_API_URLS = {"https://api.muse.ai", "https://hatch-api.meta.ai"}
ALLOWED_NOISE_HOSTS = {"hatch.metaaivm.com"}

CHUNK_MAGIC = 0xFE
HEADER_BYTES = 3
MAX_PACKET_BYTES = 160
MAX_CHUNKS = 255
MAX_MESSAGE_BYTES = 8192

VERSION = 5
MODEL = "hatch_link"
CIPHER_SUITE = "p256-hkdf-sha256-aes-gcm-v1"
POLICY_APP = "confirm_app"
AUTH_COMMUNITY = "none"
RECORD_LABEL = "hatch-link ble setup v1"
SESSION_ID_LABEL = b"hatch-link session id v1"
SENSITIVE = {
    "provision",
    "provision_v2",
    "wifi_scan",
    "ota",
    "device.ota",
    "unpair",
    "set_wifi",
    "set_auth",
}


def ts() -> str:
    return datetime.datetime.now().strftime("%H:%M:%S.%f")[:-3]


def b64u_encode(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode("ascii")


def b64u_decode(text: Any, max_chars: int = 4096) -> bytes:
    if not isinstance(text, str) or not text or len(text) > max_chars or len(text) % 4 == 1:
        raise ValueError("error_pairing_invalid_hello")
    for ch in text:
        if not (ch.isalnum() or ch in "-_"):
            raise ValueError("error_pairing_invalid_hello")
    pad = "=" * ((4 - len(text) % 4) % 4)
    return base64.urlsafe_b64decode(text + pad)


def sorted_json(obj: Any) -> str:
    return json.dumps(obj, sort_keys=True, separators=(",", ":"), ensure_ascii=False)


def encode_chunks(data: bytes, mtu: int = 23) -> list[bytes]:
    notify_max = min(mtu - 3 if mtu > 3 else 20, MAX_PACKET_BYTES)
    usable = max(1, notify_max - HEADER_BYTES)
    if not data:
        return [bytes([CHUNK_MAGIC, 0, 1])]
    total = (len(data) + usable - 1) // usable
    if total > MAX_CHUNKS:
        raise ValueError("error_payload_too_large")
    return [
        bytes([CHUNK_MAGIC, i, total]) + data[i * usable : (i + 1) * usable]
        for i in range(total)
    ]


class ChunkAssembler:
    def __init__(self, max_bytes: int = MAX_MESSAGE_BYTES) -> None:
        self.max_bytes = max_bytes
        self.buf = bytearray()
        self.total = 0
        self.next_idx = 0

    def reset(self) -> None:
        self.buf.clear()
        self.total = 0
        self.next_idx = 0

    def feed(self, packet: bytes) -> bytes | None:
        if len(packet) < HEADER_BYTES or packet[0] != CHUNK_MAGIC:
            return packet
        idx, tot = packet[1], packet[2]
        frag = packet[HEADER_BYTES:]
        if tot == 0:
            self.reset()
            return None
        if idx == 0 or tot != self.total:
            self.reset()
            self.total = tot
        if idx != self.next_idx or idx >= self.total:
            self.reset()
            return None
        if len(self.buf) + len(frag) > self.max_bytes:
            self.reset()
            return None
        self.buf.extend(frag)
        self.next_idx = idx + 1
        if self.next_idx < self.total:
            return None
        msg = bytes(self.buf)
        self.reset()
        return msg


def record_nonce(direction: int, counter: int) -> bytes:
    return bytes([direction, 0, 0, 0]) + struct.pack(">Q", counter)


def record_aad(session_id_b64: str, direction: int, counter: int) -> bytes:
    arrow = "m2d" if direction == 0 else "d2m"
    return f"{RECORD_LABEL}|{session_id_b64}|{arrow}|{counter}".encode("utf-8")


def derive_session_keys(
    ecdh_secret: bytes,
    mobile_nonce: bytes,
    device_nonce: bytes,
    transcript_hash: bytes,
) -> tuple[bytes, bytes, bytes]:
    salt = hashlib.sha256(mobile_nonce + device_nonce + transcript_hash).digest()
    session_secret = HKDF(
        algorithm=hashes.SHA256(),
        length=32,
        salt=salt,
        info=RECORD_LABEL.encode("utf-8"),
    ).derive(ecdh_secret)
    mobile_tx = HKDFExpand(
        algorithm=hashes.SHA256(),
        length=32,
        info=b"mobile->device",
    ).derive(session_secret)
    mobile_rx = HKDFExpand(
        algorithm=hashes.SHA256(),
        length=32,
        info=b"device->mobile",
    ).derive(session_secret)
    session_id = hashlib.sha256(SESSION_ID_LABEL + transcript_hash + ecdh_secret).digest()[:16]
    return mobile_tx, mobile_rx, session_id


class MusePairingSession:
    def __init__(self, sdk_token: str, firmware_version: str = "0.1.0") -> None:
        hex6 = secrets.token_hex(3)
        self.node_id = f"gadget-{hex6}"
        self.mac = f"02:ad:70:{hex6[0:2]}:{hex6[2:4]}:{hex6[4:6]}"
        self.device_id = f"hatch-link:{self.mac}"
        self.firmware_version = firmware_version or "unknown"
        self.sdk_token = sdk_token
        self.reset()

    def reset(self) -> None:
        self.state = "IDLE"
        self.rx_key: bytes | None = None
        self.tx_key: bytes | None = None
        self.session_id_b64 = ""
        self.rx_counter = 0
        self.tx_counter = 0

    @property
    def is_confirmed(self) -> bool:
        return self.state in ("READY", "PROVISIONING")

    def device_info(self, network_ready: bool = True) -> dict[str, Any]:
        return {
            "type": "device_info",
            "node_id": self.node_id,
            "version": self.firmware_version,
            "device_id": self.device_id,
            "mac": self.mac,
            "model": MODEL,
            "pairing_protocol": VERSION,
            "pairing_auth": AUTH_COMMUNITY,
            "pairing_auth_epoch": 0,
            "pairing_policy": POLICY_APP,
            "build_sha": "",
            "network_ready": network_ready,
        }

    def handle_hello(self, msg: dict[str, Any]) -> dict[str, Any]:
        if (
            msg.get("version") != VERSION
            or msg.get("pairing_auth") != AUTH_COMMUNITY
            or msg.get("pairing_policy") != POLICY_APP
        ):
            raise ValueError("error_pairing_invalid_hello")
        self.reset()
        try:
            mobile_pub = b64u_decode(msg.get("mobile_pub"))
            mobile_nonce = b64u_decode(msg.get("mobile_nonce"))
            if len(mobile_pub) != 65 or mobile_pub[0] != 0x04 or len(mobile_nonce) != 16:
                raise ValueError("error_pairing_invalid_hello")
            peer_pub = ec.EllipticCurvePublicKey.from_encoded_point(ec.SECP256R1(), mobile_pub)
            dev_priv = ec.generate_private_key(ec.SECP256R1())
            dev_pub = dev_priv.public_key().public_bytes(
                serialization.Encoding.X962,
                serialization.PublicFormat.UncompressedPoint,
            )
            shared = dev_priv.exchange(ec.ECDH(), peer_pub)
        except Exception:
            self.reset()
            raise ValueError("error_pairing_invalid_hello")

        dev_nonce = secrets.token_bytes(16)
        mobile_pub_b64 = b64u_encode(mobile_pub)
        dev_pub_b64 = b64u_encode(dev_pub)
        mobile_nonce_b64 = b64u_encode(mobile_nonce)
        dev_nonce_b64 = b64u_encode(dev_nonce)

        transcript = "\n".join(
            [
                f"hatch-link-pairing-v{VERSION}",
                f"version={VERSION}",
                "initiator_role=mobile",
                "responder_role=link",
                f"device_id={self.device_id}",
                f"node_id={self.node_id}",
                f"mac={self.mac}",
                f"model={MODEL}",
                f"firmware_version={self.firmware_version}",
                f"selected_cipher_suite={CIPHER_SUITE}",
                f"pairing_auth={AUTH_COMMUNITY}",
                "pairing_auth_epoch=0",
                f"pairing_policy={POLICY_APP}",
                "confirm_timeout_seconds=0",
                f"mobile_pub={mobile_pub_b64}",
                f"device_pub={dev_pub_b64}",
                f"mobile_nonce={mobile_nonce_b64}",
                f"device_nonce={dev_nonce_b64}",
            ]
        )
        transcript_hash = hashlib.sha256(transcript.encode("utf-8")).digest()
        rx_key, tx_key, session_id = derive_session_keys(
            shared, mobile_nonce, dev_nonce, transcript_hash
        )
        self.rx_key = rx_key
        self.tx_key = tx_key
        self.session_id_b64 = b64u_encode(session_id)
        self.state = "WAIT_CLIENT_FINISHED"

        return {
            "type": "pairing_ready",
            "version": VERSION,
            "device_id": self.device_id,
            "node_id": self.node_id,
            "mac": self.mac,
            "model": MODEL,
            "firmware_version": self.firmware_version,
            "pairing_auth": AUTH_COMMUNITY,
            "pairing_auth_epoch": 0,
            "pairing_policy": POLICY_APP,
            "device_pub": dev_pub_b64,
            "device_nonce": dev_nonce_b64,
            "transcript_hash": b64u_encode(transcript_hash),
            "session_id": self.session_id_b64,
        }

    def decrypt(self, envelope: dict[str, Any]) -> str:
        if self.state == "IDLE" or self.rx_key is None:
            self.reset()
            raise ValueError("error_pairing_decrypt")
        try:
            counter_s = envelope.get("counter")
            if (
                not isinstance(counter_s, str)
                or not counter_s.isdigit()
                or envelope.get("session_id") != self.session_id_b64
                or int(counter_s) != self.rx_counter
            ):
                raise ValueError("error_pairing_decrypt")
            ct = b64u_decode(envelope.get("ciphertext"), max_chars=16384)
            tag = b64u_decode(envelope.get("tag"))
            if len(tag) != 16:
                raise ValueError("error_pairing_decrypt")
            pt = AESGCM(self.rx_key).decrypt(
                record_nonce(0, self.rx_counter),
                ct + tag,
                record_aad(self.session_id_b64, 0, self.rx_counter),
            )
            self.rx_counter += 1
            return pt.decode("utf-8")
        except Exception:
            self.reset()
            raise ValueError("error_pairing_decrypt")

    def handle_client_finished(self, cmd: dict[str, Any]) -> bool:
        if (
            len(cmd) != 1
            or cmd.get("action") != "pairing_client_finished"
            or self.state != "WAIT_CLIENT_FINISHED"
            or self.rx_counter != 1
        ):
            self.reset()
            return False
        self.state = "READY"
        return True

    def mark_provisioning(self) -> bool:
        if self.state == "READY":
            self.state = "PROVISIONING"
        return self.state == "PROVISIONING"

    def encrypt_json(self, plaintext: str) -> dict[str, Any] | None:
        if self.state == "IDLE" or self.tx_key is None:
            return None
        counter = self.tx_counter
        sealed = AESGCM(self.tx_key).encrypt(
            record_nonce(1, counter),
            plaintext.encode("utf-8"),
            record_aad(self.session_id_b64, 1, counter),
        )
        self.tx_counter += 1
        return {
            "type": "pairing_encrypted",
            "session_id": self.session_id_b64,
            "counter": str(counter),
            "ciphertext": b64u_encode(sealed[:-16]),
            "tag": b64u_encode(sealed[-16:]),
        }

    def encrypt_status(self, status: str) -> dict[str, Any] | None:
        msg: dict[str, Any] = {"type": "status", "status": status}
        if self.sdk_token and status == "pairing_confirmed":
            msg["sdk_token"] = self.sdk_token
        return self.encrypt_json(sorted_json(msg))


class PairingResponder:
    def __init__(self, sdk_token: str, firmware_version: str = "0.1.0") -> None:
        self.session = MusePairingSession(sdk_token, firmware_version)
        self.sdk_token = sdk_token
        self.assembler = ChunkAssembler()
        self.plaintext_blocked = False
        self.completed = False

    def disconnected(self) -> None:
        if self.completed:
            return
        self.assembler.reset()
        self.plaintext_blocked = False
        self.session.reset()

    def _status(self, st: str) -> tuple[str, Any]:
        enc = self.session.encrypt_status(st)
        return ("json", enc) if enc is not None else ("raw", st)

    def verified(self, ok: bool) -> list[tuple[str, Any]]:
        if ok:
            self.completed = True
        return [self._status("auth_ok" if ok else "error_auth_failed")]

    def receive(self, write: bytes) -> tuple[list[tuple[str, Any]], dict[str, Any] | None, str]:
        msg = self.assembler.feed(write)
        if msg is None:
            return [], None, "chunk_buffered"
        out: list[tuple[str, Any]] = []
        rec, action = self._handle(msg, False, out)
        return out, rec, action

    def _handle(
        self, raw: bytes, decrypted: bool, out: list[tuple[str, Any]]
    ) -> tuple[dict[str, Any] | None, str]:
        try:
            obj = json.loads(raw.decode("utf-8"))
            if not isinstance(obj, dict):
                raise ValueError()
        except Exception:
            out.append(self._status("error_invalid_command"))
            return None, "invalid_json"

        action = obj.get("action") if isinstance(obj.get("action"), str) else ""

        if not decrypted and action == "pairing_client_hello":
            try:
                out.append(("json", self.session.handle_hello(obj)))
                self.plaintext_blocked = True
            except ValueError as e:
                out.append(self._status(str(e)))
            return None, action

        if not decrypted and action == "pairing_encrypted":
            try:
                inner = self.session.decrypt(obj)
                return self._handle(inner.encode("utf-8"), True, out)
            except ValueError as e:
                out.append(self._status(str(e)))
            return None, "pairing_encrypted_err"

        if action == "get_device_info":
            out.append(("json", self.session.device_info(network_ready=True)))
            return None, action

        if not decrypted and self.plaintext_blocked:
            return None, f"blocked_plaintext:{action}"

        if not decrypted and action in SENSITIVE:
            out.append(self._status("error_encryption_required"))
            return None, action

        if decrypted and action == "pairing_client_finished":
            ok = self.session.handle_client_finished(obj)
            out.append(self._status("pairing_confirmed" if ok else "error_pairing_decrypt"))
            return None, action

        if decrypted and action in SENSITIVE and not self.session.is_confirmed:
            out.append(self._status("error_pairing_confirm_required"))
            return None, action

        if decrypted and action == "wifi_scan":
            wifi = {
                "type": "wifi_scan_result",
                "networks": [
                    {"ssid": "Use current connection", "rssi": -40, "secure": False}
                ],
            }
            enc = self.session.encrypt_json(sorted_json(wifi))
            if enc is not None:
                out.append(("json", enc))
            return None, action

        if decrypted and action == "provision_v2":
            return self._provision(obj, out), action

        out.append(self._status("error_unknown_action"))
        return None, f"unknown:{action}"

    def _provision(self, cmd: dict[str, Any], out: list[tuple[str, Any]]) -> dict[str, Any] | None:
        def s(k: str) -> str:
            v = cmd.get(k)
            return v if isinstance(v, str) else ""

        if (
            not isinstance(cmd.get("ssid"), str)
            or not isinstance(cmd.get("password"), str)
            or not s("access_token")
            or not s("refresh_token")
            or s("token_type") != "device"
        ):
            out.append(self._status("error_missing_credentials"))
            return None

        api_url = s("api_url")
        api_url_v2 = s("api_url_v2")
        noise_host = s("noise_host")
        if (
            (api_url and api_url not in ALLOWED_API_URLS)
            or (api_url_v2 and api_url_v2 not in ALLOWED_API_URLS)
            or (noise_host and noise_host not in ALLOWED_NOISE_HOSTS)
        ):
            out.append(self._status("error_invalid_host"))
            return None

        if not self.session.mark_provisioning():
            out.append(self._status("error_pairing_confirm_required"))
            return None

        out.append(self._status("wifi_connecting"))
        out.append(self._status("wifi_connected"))

        pref = s("preferred_vm_id")
        if len(pref) > 64 or not all(0x21 <= ord(c) <= 0x7E for c in pref):
            pref = ""

        return {
            "node_id": self.session.node_id,
            "access_token": s("access_token"),
            "refresh_token": s("refresh_token"),
            "username": s("username"),
            "api_url": api_url,
            "api_url_v2": api_url_v2 or DEFAULT_API_BASE,
            "noise_host": noise_host or DEFAULT_NOISE_HOST,
            "preferred_vm_id": pref,
            "sdk_token": self.sdk_token,
        }


def to_packets(outgoing: list[tuple[str, Any]], mtu: int) -> list[bytes]:
    pkts: list[bytes] = []
    for kind, val in outgoing:
        if kind == "json":
            pkts.extend(encode_chunks(sorted_json(val).encode("utf-8"), mtu))
        else:
            pkts.append(str(val).encode("utf-8"))
    return pkts


def verify_fetch_vms(record: dict[str, Any]) -> tuple[bool, str, str]:
    api_root = (record.get("api_url_v2") or DEFAULT_API_BASE).rstrip("/")
    req = urllib.request.Request(
        f"{api_root}/fetch_vms",
        headers={
            "Authorization": f"Bearer {record['access_token']}",
            "X-API-Version": "1.0.0",
            "User-Agent": "musedive-windows/0.1.0",
        },
        method="GET",
    )
    try:
        with urllib.request.urlopen(req, timeout=15) as resp:
            body = json.loads(resp.read().decode("utf-8"))
            vms = body.get("vm_list") or []
            if not vms:
                return False, "", "Empty vm_list"
            first = vms[0]
            name = first.get("vm_name") or first.get("vm_id") or "Muse VM"
            return True, str(name), ""
    except urllib.error.HTTPError as e:
        return False, "", f"HTTP {e.code}"
    except Exception as e:
        return False, "", str(e)


def run_selftest() -> int:
    import usb1

    print("=== Bumble Muse Pairing v5 Self-Test ===")
    with usb1.USBContext() as ctx:
        devs = ctx.getDeviceList(skip_on_error=True)
        print(f"[PASS] usb1 + libusb loaded cleanly ({len(devs)} USB devices visible)")

    fake_tok = "mgst_test_1234567890"
    resp = PairingResponder(fake_tok)
    out, _, act = resp.receive(b'{"action":"get_device_info"}')
    assert act == "get_device_info" and len(out) == 1

    mob_priv = ec.generate_private_key(ec.SECP256R1())
    mob_pub = mob_priv.public_key().public_bytes(
        serialization.Encoding.X962, serialization.PublicFormat.UncompressedPoint
    )
    mob_nonce = secrets.token_bytes(16)
    hello = {
        "action": "pairing_client_hello",
        "version": 5,
        "pairing_auth": "none",
        "pairing_policy": "confirm_app",
        "mobile_pub": b64u_encode(mob_pub),
        "mobile_nonce": b64u_encode(mob_nonce),
    }
    out2, _, act2 = resp.receive(sorted_json(hello).encode("utf-8"))
    assert act2 == "pairing_client_hello"
    ready = out2[0][1]
    dev_pub = b64u_decode(ready["device_pub"])
    dev_nonce = b64u_decode(ready["device_nonce"])
    th = b64u_decode(ready["transcript_hash"])
    shared = mob_priv.exchange(
        ec.ECDH(), ec.EllipticCurvePublicKey.from_encoded_point(ec.SECP256R1(), dev_pub)
    )
    mtx, mrx, sid = derive_session_keys(shared, mob_nonce, dev_nonce, th)
    sid_b64 = b64u_encode(sid)
    assert sid_b64 == ready["session_id"]

    def enc_m2d(obj: dict[str, Any], ctr: int) -> bytes:
        s = AESGCM(mtx).encrypt(
            record_nonce(0, ctr),
            sorted_json(obj).encode("utf-8"),
            record_aad(sid_b64, 0, ctr),
        )
        return sorted_json(
            {
                "action": "pairing_encrypted",
                "session_id": sid_b64,
                "counter": str(ctr),
                "ciphertext": b64u_encode(s[:-16]),
                "tag": b64u_encode(s[-16:]),
            }
        ).encode("utf-8")

    def dec_d2m(env: dict[str, Any], ctr: int) -> dict[str, Any]:
        ct = b64u_decode(env["ciphertext"])
        tag = b64u_decode(env["tag"])
        pt = AESGCM(mrx).decrypt(record_nonce(1, ctr), ct + tag, record_aad(sid_b64, 1, ctr))
        return json.loads(pt.decode("utf-8"))

    out3, _, _ = resp.receive(enc_m2d({"action": "pairing_client_finished"}, 0))
    assert dec_d2m(out3[0][1], 0)["sdk_token"] == fake_tok

    out4, _, _ = resp.receive(enc_m2d({"action": "wifi_scan"}, 1))
    assert dec_d2m(out4[0][1], 1)["type"] == "wifi_scan_result"

    # Simulate realistic >800B provision_v2 chunked at MTU=256 (253B usable!)
    prov = {
        "action": "provision_v2",
        "ssid": "Use current connection",
        "password": "",
        "access_token": "eyJ" + "A" * 400,
        "refresh_token": "hatch_refresh:" + "B" * 200,
        "token_type": "device",
        "username": "u",
        "api_url": "https://api.muse.ai",
        "api_url_v2": "https://api.muse.ai",
        "noise_host": "hatch.metaaivm.com",
    }
    prov_chunks = encode_chunks(enc_m2d(prov, 2), mtu=256)
    assert len(prov_chunks) >= 4 and all(len(c) <= 160 for c in prov_chunks)
    rec = None
    out5 = []
    for c in prov_chunks:
        out5, rec, _ = resp.receive(c)
    assert rec is not None and len(out5) == 2
    assert dec_d2m(out5[0][1], 2)["status"] == "wifi_connecting"
    assert dec_d2m(out5[1][1], 3)["status"] == "wifi_connected"
    out6 = resp.verified(True)
    assert dec_d2m(out6[0][1], 4)["status"] == "auth_ok"
    print(f"[PASS] Full Pairing v5 + chunked >800B provision_v2 at MTU=256 passed ({len(prov_chunks)} chunks)!")
    return 0


async def run_live(transport_spec: str, sdk_token: str, out_json: Path) -> int:
    from bumble.core import AdvertisingData
    from bumble.device import Connection, Device
    from bumble.gatt import Characteristic, CharacteristicValue, Service
    from bumble.hci import Address
    from bumble.transport import open_transport_or_link

    print(f"[{ts()}][INIT] Opening Bumble transport '{transport_spec}'...")
    responder = PairingResponder(sdk_token)
    print(f"[{ts()}][INIT] Gadget identity: node_id={responder.session.node_id}, mac={responder.session.mac}")

    async with await open_transport_or_link(transport_spec) as hci_transport:
        device = Device.with_hci(
            "MG-win",
            Address(responder.session.mac, Address.RANDOM_DEVICE_ADDRESS),
            hci_transport.source,
            hci_transport.sink,
        )
        # KEY FIX: Cap server ATT MTU to 256 so Android 14+ Muse App never tries 514-byte writes!
        device.gatt_server.max_mtu = 256

        done_event = asyncio.Event()
        exit_code = 1
        active_conn: Connection | None = None
        last_sent = b""
        tx_queue: asyncio.Queue[bytes] = asyncio.Queue()

        def on_rx_write(connection: Connection | None, value: bytes) -> None:
            nonlocal active_conn
            if connection is not None:
                active_conn = connection
            mtu = connection.att_mtu if connection is not None else 23
            hdr = (
                f"chunk {value[1] + 1}/{value[2]}"
                if len(value) >= 3 and value[0] == CHUNK_MAGIC
                else f"raw={value[:4].hex().upper()}"
            )
            print(f"[{ts()}][RX] {len(value)}B ({hdr}) mtu={mtu}", flush=True)
            outgoing, record, action = responder.receive(value)
            print(f"[{ts()}][PAIR] action='{action}' -> {len(outgoing)} outgoing (mtu={mtu})", flush=True)
            for pkt in to_packets(outgoing, mtu):
                tx_queue.put_nowait(pkt)
            if record is not None:
                asyncio.create_task(handle_provision(record, mtu))

        async def handle_provision(record: dict[str, Any], mtu: int) -> None:
            nonlocal exit_code
            print(f"[{ts()}][VERIFY] Received provision_v2 for node_id={record['node_id']}! Checking /fetch_vms...", flush=True)
            ok, vm_name, err = await asyncio.to_thread(verify_fetch_vms, record)
            verdict = responder.verified(ok)
            for pkt in to_packets(verdict, mtu):
                tx_queue.put_nowait(pkt)
            if ok:
                out_json.write_text(json.dumps(record, indent=2), encoding="utf-8")
                print(f"[{ts()}][SUCCESS] Verified against Muse! VM='{vm_name}'. Saved to {out_json}", flush=True)
                print(f"[{ts()}][SUCCESS] Sent encrypted 'auth_ok' to Muse App!", flush=True)
                exit_code = 0
                await asyncio.sleep(3.0)
                done_event.set()
            else:
                print(f"[{ts()}][FAIL] /fetch_vms failed: {err}. Sent error_auth_failed.", flush=True)

        tx_char = Characteristic(
            TX_UUID,
            Characteristic.Properties.READ | Characteristic.Properties.NOTIFY,
            Characteristic.READABLE,
            CharacteristicValue(read=lambda _conn: last_sent),
        )
        rx_char = Characteristic(
            RX_UUID,
            Characteristic.Properties.WRITE | Characteristic.Properties.WRITE_WITHOUT_RESPONSE,
            Characteristic.WRITEABLE,
            CharacteristicValue(write=on_rx_write),
        )
        device.add_service(Service(SERVICE_UUID, [rx_char, tx_char]))

        def on_connection(connection: Connection) -> None:
            nonlocal active_conn
            active_conn = connection
            print(f"[{ts()}][BLE] Connected: {connection.peer_address} (initial att_mtu={connection.att_mtu})", flush=True)

            def on_mtu() -> None:
                print(f"[{ts()}][BLE] Negotiated ATT MTU = {connection.att_mtu} (capped <= 256!)", flush=True)

            def on_disc(reason: int) -> None:
                nonlocal active_conn
                print(f"[{ts()}][BLE] Disconnected (reason={reason})", flush=True)
                if active_conn is connection:
                    active_conn = None
                if responder.completed:
                    done_event.set()
                else:
                    responder.disconnected()

            connection.on("connection_att_mtu_update", on_mtu)
            connection.on("disconnection", on_disc)

        device.on("connection", on_connection)

        async def tx_sender() -> None:
            nonlocal last_sent
            sent = 0
            while True:
                pkt = await tx_queue.get()
                conn = active_conn
                if conn is None:
                    continue
                try:
                    await device.notify_subscribers(tx_char, value=pkt, force=True)
                    last_sent = pkt
                    sent += 1
                    print(f"[{ts()}][TX] Notify #{sent} ({len(pkt)}B) OK", flush=True)
                    await asyncio.sleep(0.012)
                except Exception as e:
                    print(f"[{ts()}][TX] Notify FAILED: {e}", flush=True)

        await device.power_on()
        print(f"[{ts()}][BLE] Controller powered on! max_mtu={device.gatt_server.max_mtu}", flush=True)

        # Primary ADV: Flags + 128-bit Service UUID + short local name "MG-win" (29B <= 31B)
        adv_data = bytes(
            AdvertisingData(
                [
                    (AdvertisingData.FLAGS, bytes([0x06])),
                    (
                        AdvertisingData.COMPLETE_LIST_OF_128_BIT_SERVICE_CLASS_UUIDS,
                        bytes(reversed(bytes.fromhex(SERVICE_UUID.replace("-", "")))),
                    ),
                    (AdvertisingData.COMPLETE_LOCAL_NAME, b"MG-win"),
                ]
            )
        )
        # Scan Response: Manufacturer Data 0xFFFF + 0x00 (unpaired flag)
        scan_resp = bytes(
            AdvertisingData(
                [
                    (AdvertisingData.MANUFACTURER_SPECIFIC_DATA, b"\xff\xff\x00"),
                ]
            )
        )
        await device.start_advertising(
            advertising_data=adv_data,
            scan_response_data=scan_resp,
            auto_restart=True,
        )
        print(f"[{ts()}][READY] Advertising as 'MG-win' + 0xFFFF + MTU=256!", flush=True)
        print(f"[{ts()}][READY] Open Muse App -> Devices -> Allow community devices -> Add 'MG-win'.", flush=True)

        sender_task = asyncio.create_task(tx_sender())
        try:
            await asyncio.wait_for(done_event.wait(), timeout=180.0)
        except asyncio.TimeoutError:
            print(f"[{ts()}][TIMEOUT] 3-minute pairing window elapsed.", flush=True)
        finally:
            sender_task.cancel()
            try:
                await device.stop_advertising()
            except Exception:
                pass
    return exit_code


def main() -> int:
    if len(sys.argv) >= 2 and sys.argv[1] == "--selftest":
        return run_selftest()
    sdk_token = os.environ.get("MUSE_SDK_TOKEN", "").strip()
    if not sdk_token.startswith("mgst_"):
        print("ERROR: MUSE_SDK_TOKEN env var missing or invalid.", file=sys.stderr)
        return 1
    transport = sys.argv[1] if len(sys.argv) >= 2 else "usb:8087:0033"
    out_path = Path(sys.argv[2]) if len(sys.argv) >= 3 else Path(__file__).parent / "muse-pairing.json"
    return asyncio.run(run_live(transport, sdk_token, out_path))


if __name__ == "__main__":
    raise SystemExit(main())

// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0

package com.musebridge.android.core

import kotlin.test.Test
import kotlin.test.assertEquals

class GadgetIdentityTest {
    @Test
    fun museListsThePhoneUnderTheAndroidName() {
        assertEquals("MuseBridge Android", GadgetIdentity.DISPLAY_NAME)
    }
}

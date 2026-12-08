package com.example.hacallback.call

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallLogSupportTest {
    @Test fun pixelOnAndroid11IsSupported() = assertTrue(CallLogSupport.supported(30, "Google"))

    @Test fun androidBefore11IsNot() = assertFalse(CallLogSupport.supported(29, "Google"))

    @Test fun samsungOnAndroid16IsNot() = assertFalse(CallLogSupport.supported(36, "samsung"))

    @Test fun samsungOnAndroid17Is() = assertTrue(CallLogSupport.supported(37, "samsung"))

    @Test fun samsungIsMatchedWhateverTheCase() = assertFalse(CallLogSupport.supported(36, "Samsung"))
}

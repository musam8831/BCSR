package org.pide.bcsr.core.sensing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class PackageHashTest {
    @Test fun sameInputsSameHash() {
        assertEquals(packageHash("com.example.app", "abcd"), packageHash("com.example.app", "abcd"))
    }

    @Test fun saltChangesHash() {
        assertNotEquals(packageHash("com.example.app", "aaaa"), packageHash("com.example.app", "bbbb"))
    }

    @Test fun packageChangesHash() {
        assertNotEquals(packageHash("com.a", "salt"), packageHash("com.b", "salt"))
    }
}

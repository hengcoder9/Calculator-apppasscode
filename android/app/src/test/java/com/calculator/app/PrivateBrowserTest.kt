package com.calculator.app

import org.junit.Assert.assertEquals
import org.junit.Test

class PrivateBrowserTest {
    @Test
    fun webAddressesOpenDirectly() {
        assertEquals("https://wikipedia.org", PrivateBrowser.urlFor("wikipedia.org"))
        assertEquals("https://example.com/a?b=1", PrivateBrowser.urlFor("  https://example.com/a?b=1 "))
    }

    @Test
    fun otherTextIsAGoogleSearch() {
        assertEquals("https://www.google.com/search?q=cat+videos", PrivateBrowser.urlFor("cat videos"))
        assertEquals("https://www.google.com/search?q=calculator", PrivateBrowser.urlFor("calculator"))
    }

    @Test
    fun emptyOpensTheHomePage() {
        assertEquals(PrivateBrowser.HOME, PrivateBrowser.urlFor("   "))
    }
}

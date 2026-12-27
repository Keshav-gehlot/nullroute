package io.github.keshavgehlot.nullroute.core

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Reads the pack the compiler makes from compiler/tests/engine-sample.txt, one rule per feature. */
class FilterPackTest {
    private val bytes = javaClass.getResourceAsStream("/engine-sample.bin")!!.readBytes()
    private val pack = FilterPack(bytes)
    private val rules = pack.requests

    private fun host(url: String) = url.substringAfter("://").substringBefore('/').substringBefore('?')
    private fun decide(url: String, type: Int, from: String = "other.example", listed: Boolean = false, method: String = "GET") =
        rules.decide(url, host(url), type, rules.origin(from), listed, method)
    private fun blocked(url: String, type: Int = ReqType.SCRIPT, from: String = "other.example", method: String = "GET") =
        decide(url, type, from, method = method).action == RequestRules.Action.BLOCK

    @Test
    fun pathsAndExceptions() {
        assertTrue(blocked("https://cdn.site.example/banner/a.js"))
        assertTrue(blocked("https://CDN.site.example/Banner/a.js"), "addresses match in any case")
        assertFalse(blocked("https://cdn.site.example/other/a.js"))
        assertFalse(blocked("https://cdn.site.example/banner/ok.js"))
        assertTrue(blocked("https://cdn.site.example/banner/ok.js", ReqType.IMAGE), "the exception is for scripts only")
        assertFalse(blocked("https://notcdn.site.example.evil.example/x"))
    }

    @Test
    fun typesAndParties() {
        assertTrue(blocked("https://img.example/pixel.gif?u=1", ReqType.IMAGE))
        assertFalse(blocked("https://img.example/pixel.gif?u=1", ReqType.SCRIPT))
        assertFalse(blocked("https://img.other.example/pixel.gif?u=1", ReqType.IMAGE, from = "other.example"), "same site isn't third-party")
        assertTrue(blocked("https://img.example/pixel.gif?u=1", ReqType.SCRIPT or ReqType.IMAGE), "an unknown kind counts as each it might be")
    }

    @Test
    fun domainLists() {
        assertTrue(blocked("https://track.example/collect?x", from = "shop.example"))
        assertTrue(blocked("https://track.example/collect?x", from = "www.shop.example"))
        assertFalse(blocked("https://track.example/collect?x", from = "help.shop.example"))
        assertFalse(blocked("https://track.example/collect?x", from = "news.example"))
        assertFalse(blocked("https://track.example/collect?x", ReqType.PING, from = "shop.example"))
        for (from in listOf("shop.com", "www.shop.co.uk", "shop.example")) assertTrue(blocked("https://brand.example/promo.js", from = from), from)
        assertFalse(blocked("https://brand.example/promo.js", from = "myshop.com"))
        assertFalse(blocked("https://brand.example/promo.js", from = "shop.evil.com"), "shop.* means the site is called shop")
    }

    @Test
    fun anchorsCaseAndRegex() {
        assertTrue(blocked("https://start.example/ad-1.js"))
        assertFalse(blocked("https://x.example/?u=https://start.example/ad"))
        assertTrue(blocked("https://a.example/end.js"))
        assertFalse(blocked("https://a.example/end.js?x"))
        assertTrue(blocked("https://upper.example/AdFrame"))
        assertFalse(blocked("https://upper.example/adframe"))
        assertTrue(blocked("https://abcdefgh.regex.example/x.js"))
        assertFalse(blocked("https://abc.regex.example/x.js"))
    }

    @Test
    fun methodsImportantAndDenyAllow() {
        assertTrue(blocked("https://post.example/x", ReqType.XHR, method = "POST"))
        assertFalse(blocked("https://post.example/x", ReqType.XHR))
        assertTrue(blocked("https://important.example/x.js"), "\$important beats an exception")
        assertTrue(blocked("https://a.deny.example/x"))
        assertFalse(blocked("https://ok.deny.example/x"))
    }

    @Test
    fun standInsInsteadOfFailures() {
        val d = decide("https://loader.example/ad.js", ReqType.SCRIPT)
        assertEquals(RequestRules.Action.STAND_IN, d.action)
        assertEquals("noop.js", d.standIn)
        assertEquals("noop.js", decide("https://maybe.example/ad.js", ReqType.SCRIPT).standIn, "redirect-rule adds a stand-in to another rule's block")
        assertNull(decide("https://maybe.example/ad.js", ReqType.SCRIPT, from = "player.example").standIn)
        assertTrue(blocked("https://maybe.example/ad.js", from = "player.example"))
    }

    @Test
    fun popUpsAndWholePages() {
        val popup = ReqType.POPUP or ReqType.PAGE
        assertTrue(blocked("https://pop.example/go", popup))
        assertFalse(blocked("https://pop.example/go", ReqType.SCRIPT))
        assertTrue(blocked("https://whole.example/", ReqType.PAGE))
        assertFalse(blocked("https://whole.example/x.js"))
        for (t in listOf(popup, ReqType.PAGE, ReqType.SCRIPT, ReqType.IMAGE)) assertTrue(blocked("https://everything.example/x", t))
        assertTrue(rules.pageExempt("https://friend.example/a", "friend.example"))
        assertFalse(rules.pageExempt("https://other.example/a", "other.example"))
    }

    @Test
    fun theHostListCountsUnlessAnExceptionSaysOtherwise() {
        assertEquals(RequestRules.Action.BLOCK, decide("https://listed.example/x", ReqType.XHR, listed = true).action)
        assertEquals(RequestRules.Action.ALLOW, decide("https://cdn.site.example/banner/ok.js", ReqType.SCRIPT, listed = true).action)
    }

    @Test
    fun hiding() {
        val other = pack.pages.site("other.example")
        assertTrue("[data-ad=\"1\"]" in other.css, "rules without a class or id apply at once")
        assertFalse(".ad-slot" in other.css, "class rules wait until the class shows up")
        val lines = other.forTokens(".ad-slot #sponsor .none").trim().lines()
        assertTrue(lines.any { it.startsWith(".ad-slot") && "#sponsor" in it && ":has(" !in it })
        assertTrue(lines.any { it.startsWith(".ad-slot:has(") }, "a rule old WebViews can't read stands alone")
        assertEquals("", other.forTokens(".none"))

        val own = pack.pages.site("www.site.example")
        assertTrue(".own-ad" in own.css)
        assertFalse(Regex("""\.ad-slot[,{]""").containsMatchIn(own.forTokens(".ad-slot")), "the site has an exception for it")
        assertTrue(".deal-of-day" in pack.pages.site("shop.co.uk").css)
        assertEquals("", pack.pages.site("clean.example").css)
        assertFalse(pack.pages.site("bare.example").generic)
        assertEquals("", pack.pages.site("bare.example").forTokens(".ad-slot"))
    }

    @Test
    fun pageFixes() {
        assertEquals("""[["set-constant","ads","false"],["no-window-open-if"]]""", pack.pages.site("site.example").scripts)
        assertEquals("""[["no-window-open-if"]]""", pack.pages.site("www.site.example").scripts)
        assertEquals("""[["no-window-open-if"]]""", pack.pages.site("m.video.com").scripts)
        assertEquals("[]", pack.pages.site("other.example").scripts)
    }

    @Test
    fun publicSuffixes() {
        val s = pack.suffixes
        for ((host, site) in listOf(
            "a.b.example" to "b.example", "news.bbc.co.uk" to "bbc.co.uk", "bbc.co.uk" to "bbc.co.uk", "co.uk" to "co.uk", "x.y.ck" to "x.y.ck",
            "www.ck" to "www.ck", "a.www.ck" to "www.ck", "me.blogspot.com" to "me.blogspot.com", "a.b.unknown" to "b.unknown", "10.0.0.1" to "10.0.0.1", "localhost" to "localhost",
        )) assertEquals(site, s.site(host), host)
        assertTrue(s.isPublic("co.uk")); assertFalse(s.isPublic("js"))
    }

    @Test
    fun damagedPacksAreRefused() {
        assertFailsWith<IllegalArgumentException> { FilterPack(ByteArray(64)) }
        assertFailsWith<IllegalArgumentException> { FilterPack(bytes.copyOf(bytes.size / 2)) }
        assertFailsWith<Exception> { FilterPack(ByteArray(0)) }
    }
}

class HostSetTest {
    @Test
    fun coversSubdomainsOnly() {
        val s = HostSet.of(listOf("ads.example.com", "tracker.net"))
        assertTrue(s.has("tracker.net") && !s.has("a.tracker.net"))
        assertTrue(s.covers("tracker.net") && s.covers("a.b.tracker.net") && s.covers("x.ads.example.com"))
        assertFalse(s.covers("example.com") || s.covers("mytracker.net") || s.covers("net") || HostSet.EMPTY.covers("tracker.net"))
    }

    @Test
    fun readsAnyLineShape() {
        val s = HostSet.read("a.com\r\n0.0.0.0 B.com # note\n#c.com\n\n1.2.3.4\nnodot\nbad..com\nend.com.\nx_y.com\na.com\nd.com".byteInputStream())
        assertEquals(5, s.size)
        for (d in listOf("a.com", "b.com", "end.com", "x_y.com", "d.com")) assertTrue(s.has(d), d)
    }

    /** host-sample.bin is what the compiler writes for a.com and tracker.net; test_compiler.py checks that it still does. */
    @Test
    fun readsTheCompilersHashes() {
        val bytes = java.io.File("../../compiler/tests/host-sample.bin").readBytes()
        val s = HostSet.read(bytes.inputStream())
        assertEquals(2, s.size)
        assertTrue(s.covers("a.com") && s.covers("x.tracker.net") && !s.covers("b.com"))
        assertFailsWith<IllegalArgumentException> { HostSet.read(bytes.copyOf(bytes.size - 3).inputStream()) }
        val real = java.io.File("../../dist/dns/blocklist.bin")
        if (real.exists()) assertEquals(HostSet.read(java.io.File("../../dist/dns/blocklist.txt").inputStream()).size, HostSet.read(real.inputStream()).size)
    }

    @Test
    fun listsLongerThanTheFirstGuess() {
        val s = HostSet.read((1..200_000).joinToString("\n") { "host$it.example.org" }.byteInputStream())
        assertEquals(200_000, s.size)
        assertTrue(s.has("host1.example.org") && s.has("host200000.example.org") && !s.has("host200001.example.org"))
    }
}

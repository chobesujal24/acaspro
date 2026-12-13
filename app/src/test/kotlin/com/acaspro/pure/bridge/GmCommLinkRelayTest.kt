package com.acaspro.pure.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class GmCommLinkRelayTest {

    private class Recorder : GmCommLinkRelay.GmWebViewDispatcher {
        val scripts = mutableListOf<String>()
        override fun dispatch(script: String) {
            synchronized(scripts) { scripts += script }
        }
        fun snapshot(): List<String> = synchronized(scripts) { scripts.toList() }
    }

    /** Decodes the JS string literal produced by GmCommLinkRelay.dispatchScript. */
    private fun payloadOf(script: String): String {
        val start = script.indexOf('"') + 1
        val end = script.lastIndexOf('"')
        val encoded = script.substring(start, end)
        val out = StringBuilder()
        var i = 0
        while(i < encoded.length) {
            val ch = encoded[i]
            if(ch == '\\' && i + 1 < encoded.length) {
                i++
                when(encoded[i]) {
                    'n' -> out.append('\n')
                    'r' -> out.append('\r')
                    't' -> out.append('\t')
                    'b' -> out.append('\b')
                    'f' -> out.append('\u000C')
                    'u' -> {
                        out.append(encoded.substring(i + 1, i + 5).toInt(16).toChar())
                        i += 4
                    }
                    else -> out.append(encoded[i])
                }
            } else {
                out.append(ch)
            }
            i++
        }
        return out.toString()
    }

    private fun relay(): Triple<GmCommLinkRelay, Recorder, Recorder> {
        val persistence = InMemoryGmPersistence()
        val relay = GmCommLinkRelay(persistence)
        val gui = Recorder()
        val site = Recorder()
        relay.registerWebView("gui", gui)
        relay.registerWebView("site", site)
        return Triple(relay, gui, site)
    }

    @Test
    fun `getValue and listValues are shared and persisted as JSON`() {
        val persistence = InMemoryGmPersistence()
        persistence.put("AcasConfig", "{\"global\":{\"engine\":\"stockfish\"}}")
        val relay = GmCommLinkRelay(persistence)
        assertEquals(
            "{\"global\":{\"engine\":\"stockfish\"}}",
            relay.getValue("gui", "AcasConfig")
        )
        assertEquals("[\"AcasConfig\"]", relay.listValues("site"))
        assertNull(relay.getValue("site", "missing"))
    }

    @Test
    fun `setValue immediately dispatches only to the other WebView listeners`() {
        val (relay, gui, site) = relay()
        relay.addValueChangeListener("gui", "gui-bell", "commlink-bell")
        relay.addValueChangeListener("site", "site-bell", "commlink-bell")
        relay.addValueChangeListener("site", "site-other", "AcasConfig")

        relay.setValue("gui", "commlink-bell", "{\"t\":42}")

        val siteScripts = site.snapshot()
        val guiScripts = gui.snapshot()
        assertEquals(1, siteScripts.size)
        assertEquals(0, guiScripts.size)
        val payload = payloadOf(siteScripts[0])
        assertTrue(payload, payload.contains("\"listenerId\":\"site-bell\""))
        assertTrue(payload, payload.contains("\"key\":\"commlink-bell\""))
        assertTrue(payload, payload.contains("\"newValue\":\"{\\\"t\\\":42}\""))
        assertTrue(payload, payload.contains("\"remote\":true"))
        assertEquals(1L, relay.versionOf("commlink-bell"))
    }

    @Test
    fun `deleteValue dispatches with null new value and no stale listeners`() {
        val (relay, gui, site) = relay()
        relay.setValue("gui", "commlink-packet-1", "{\"id\":1}")
        relay.addValueChangeListener("site", "site-bell", "commlink-packet-1")
        relay.deleteValue("gui", "commlink-packet-1")

        assertNull(relay.getValue("site", "commlink-packet-1"))
        val payload = payloadOf(site.snapshot().single())
        assertTrue(payload, payload.contains("\"oldValue\":\"{\\\"id\\\":1}\""))
        assertTrue(payload, payload.contains("\"newValue\":null"))
        assertEquals(emptyList<String>(), gui.snapshot())
    }

    @Test
    fun `removeValueChangeListener stops delivery and is WebView scoped`() {
        val (relay, gui, site) = relay()
        relay.addValueChangeListener("site", "s1", "key")
        assertFalse(relay.removeValueChangeListener("gui", "s1"))
        assertEquals(1, relay.listenerCount("site"))
        assertTrue(relay.removeValueChangeListener("site", "s1"))
        relay.setValue("gui", "key", "1")
        assertEquals(emptyList<String>(), site.snapshot())
        assertEquals(0, relay.listenerCount())
    }

    @Test
    fun `clearListeners only drops the reloaded WebView`() {
        val (relay, _, site) = relay()
        relay.addValueChangeListener("gui", "g1", "k")
        relay.addValueChangeListener("gui", "g2", "k")
        relay.addValueChangeListener("site", "s1", "k")
        assertEquals(2, relay.clearListeners("gui"))
        assertEquals(1, relay.listenerCount())
        relay.setValue("gui", "k", "2")
        assertEquals(1, site.snapshot().size)
        val payload = payloadOf(site.snapshot().single())
        assertTrue(payload, payload.contains("\"listenerId\":\"s1\""))
    }

    @Test
    fun `unregisterWebView removes its dispatcher and listeners`() {
        val (relay, _, site) = relay()
        relay.addValueChangeListener("site", "s1", "k")
        relay.unregisterWebView("site")
        relay.setValue("gui", "k", "3")
        assertEquals(emptyList<String>(), site.snapshot())
        assertEquals(0, relay.listenerCount())
    }

    @Test(expected = IllegalArgumentException::class)
    fun `listener ids cannot be hijacked across WebViews`() {
        val (relay, _, _) = relay()
        relay.addValueChangeListener("gui", "shared", "k")
        relay.addValueChangeListener("site", "shared", "k")
    }

    @Test
    fun `JSON quoting escapes control characters and quotes`() {
        assertEquals("\"a\\\"b\\\\c\\n\"", GmCommLinkRelay.jsonQuote("a\"b\\c\n"))
        assertEquals("\"\\u0001\"", GmCommLinkRelay.jsonQuote("\u0001"))
        val script = GmCommLinkRelay.dispatchScript("l1", "k\"1", null, "{\"v\":1}")
        assertTrue(script.startsWith("window.__acasGmDispatch && window.__acasGmDispatch("))
        val payload = payloadOf(script)
        assertTrue(payload, payload.contains("\"key\":\"k\\\"1\""))
    }

    @Test
    fun `concurrent writes and reads stay consistent`() {
        val (relay, gui, site) = relay()
        relay.addValueChangeListener("site", "s1", "counter")
        val threads = 8
        val perThread = 50
        val latch = CountDownLatch(threads)
        val pool = Executors.newFixedThreadPool(threads)
        repeat(threads) { worker ->
            pool.execute {
                repeat(perThread) { index ->
                    val key = "counter"
                    relay.setValue("gui", key, "{\"worker\":$worker,\"i\":$index}")
                }
                latch.countDown()
            }
        }
        assertTrue(latch.await(20, TimeUnit.SECONDS))
        pool.shutdown()
        assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS))
        assertEquals((threads * perThread).toLong(), relay.versionOf("counter"))
        assertEquals(threads * perThread, site.snapshot().size)
        assertEquals(emptyList<String>(), gui.snapshot())
        assertTrue(relay.getValue("site", "counter")!!.startsWith("{\"worker\":"))
    }
}

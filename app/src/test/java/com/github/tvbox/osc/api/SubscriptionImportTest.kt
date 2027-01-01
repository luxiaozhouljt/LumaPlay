package com.github.tvbox.osc.api

import okhttp3.ResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class SubscriptionImportTest {
    @get:Rule val files = TemporaryFolder()

    @Test
    fun importingOneFileMakesAnIndependentPrivateCopy() {
        val json = """{"sites":[{"key":"a","api":"https://example.org/site"}]}"""
        val imported = SubscriptionImport.readDocument(json.byteInputStream(), emptySet()) as SubscriptionImport.Local
        LocalSubscription.save(files.root, imported)
        assertEquals(json, LocalSubscription.load(files.root, imported.url))
        assertNull(SubscriptionImport.displayAddress(imported.url))
        assertNull(SubscriptionImport.address(imported.url))
        assertNull(SubscriptionImport.address("content://provider/private/config.json"))
        assertNull(SubscriptionImport.displayAddress("clan://localhost/Download/private.json"))

        LocalSubscription.delete(files.root, imported.url)
        assertThrows(IOException::class.java) { LocalSubscription.load(files.root, imported.url) }
        // 从备份恢复的列表里可能已有该标识，仍允许重新导入同一个文件。
        val restored = SubscriptionImport.readDocument(json.byteInputStream(), setOf(imported.url)) as SubscriptionImport.Local
        assertEquals(imported.url, restored.url)
        LocalSubscription.save(files.root, restored)
        assertEquals(json, LocalSubscription.load(files.root, imported.url))
    }

    @Test
    fun malformedIdentifiersCannotReferToArbitraryFiles() {
        val unrelated = files.newFile("other.json")
        unrelated.writeText("{}")
        val forged = "local://../other"
        assertThrows(IOException::class.java) { LocalSubscription.load(files.root, forged) }
        LocalSubscription.delete(files.root, forged)
        assertTrue(unrelated.exists())
    }

    @Test
    fun oneDocumentNeverGrantsAccessToOtherLocalFiles() {
        for (value in listOf("./lib.js", "../lib.js", "clan://localhost/lib.js", "file:///sdcard/lib.js")) {
            val json = """{"sites":[{"key":"a","api":"$value"}]}"""
            val result = SubscriptionImport.readDocument(json.byteInputStream(), emptySet())
            assertTrue(result is SubscriptionImport.Rejected && result.reason == SubscriptionImport.Failure.OTHER_FILES)
        }
        val invalid = "<html>Error</html>".byteInputStream()
        assertTrue(SubscriptionImport.readDocument(invalid, emptySet()) is SubscriptionImport.Rejected)
        val large = ByteArray(8 * 1024 * 1024 + 1).inputStream()
        assertTrue(SubscriptionImport.readDocument(large, emptySet()) is SubscriptionImport.Rejected)
    }

    @Test
    fun localRouteListsStillImportNetworkEntries() {
        val json = """{"urls":[{"name":"示例","url":"https://example.org/routes"}]}"""
        val routes = SubscriptionImport.readDocument(json.byteInputStream(), emptySet()) as SubscriptionImport.Routes
        assertEquals("https://example.org/routes", routes.items.single().url)
    }

    @Test
    fun malformedInputNeverBecomesARequest() {
        for (input in listOf("", "http", "https://", "http:///bad", "http://bad host",
            "http://test:99999", "https://example.org/a\nb", "ftp://host/file",
            "assets://builtin/foo", "clan://localhost", "https://host/file;pk;")) {
            assertNull(input, SubscriptionImport.address(input))
        }
    }

    @Test
    fun normalizeDuplicatesPreservingQueryAndLocalKey() {
        val input = "  HTTPS://Example.org:443/config?user=%2B#section;pk;localKey  "
        val saved = requireNotNull(SubscriptionImport.address(input))
        assertEquals("https://example.org/config?user=%2B;pk;localKey", saved)
        assertEquals("https://example.org/config?user=%2B", SubscriptionImport.requestUrl(saved))
        assertEquals("clan://localhost/Download/a%20b.json",
            SubscriptionImport.address("clan://localhost/Download/a b.json"))
    }

    @Test
    fun addressPreviewHidesCredentialsAndLocalKey() {
        assertEquals("https://example.org/config", SubscriptionImport.displayAddress(
            "https://user:pass@example.org/config?key=secret#private;pk;hidden"))
        assertEquals("https://example.org/config", SubscriptionImport.displayAddress(
            "https://example.org/config;pk;hidden"))
    }

    @Test
    fun onlyUsableSingleConfigsCanReplaceCurrentSelection() {
        val site = """{ /* TVBox */ "sites":[{"key":"a","api":"x"}]}"""
        val live = """{"lives":[{"url":"https://example.org/live"}]}"""
        for (config in listOf(site, live)) {
            assertSame(SubscriptionImport.Single, SubscriptionImport.parse(config, emptySet()))
        }
        for (invalid in listOf("", "null", "<html>404</html>", "{}", "{", site + "{}",
            """{"sites":[{"key":"only-key"}]}""", """{"lives":[]}""", """{"error":"forbidden"}""")) {
            assertTrue(invalid, SubscriptionImport.parse(invalid, emptySet()) is SubscriptionImport.Rejected)
        }
    }

    @Test
    fun invalidEntriesDoNotFallBackToTheListUrlOrReplaceTheSelection() {
        val json = """{"urls":[
            null, 1, {"name":"  ","url":"https://unused.org"},
            {"name":"旧","url":"https://EXAMPLE.org:443/a"},
            {"name":" 新-1 ","url":" https://example.org/b "},
            {"name":"重复","url":"https://example.org/b#fragment"},
            {"name":"坏","url":{}}, {"name":"本地","url":"clan://localhost/a.json"}
        ]}"""
        val existing = mutableSetOf("https://example.org/a")
        val routes = SubscriptionImport.parse(json, existing) as SubscriptionImport.Routes
        assertEquals(listOf("新-1", "本地"), routes.items.map { it.name })
        assertEquals(listOf("https://example.org/b", "clan://localhost/a.json"), routes.items.map { it.url })
        assertFalse(routes.items.any { it.isChecked })
        assertEquals(6, routes.skipped)
        assertEquals(setOf("https://example.org/a"), existing)
    }

    @Test
    fun warehouseOnlyOffersValidUniqueChoices() {
        val json = """{"storeHouse":[
            {"sourceName":"无效","sourceUrl":"not-a-url"},
            {"sourceName":"仓库","sourceUrl":"https://example.org/a"},
            {"sourceName":"重复","sourceUrl":"https://example.org/a"}
        ]}"""
        val choices = SubscriptionImport.parse(json, emptySet()) as SubscriptionImport.Warehouses
        assertEquals("仓库", choices.items.single().sourceName)
        assertEquals("https://example.org/a", choices.items.single().sourceUrl)
    }

    @Test
    fun emptyMalformedOrDuplicateListsAreRejected() {
        for (json in listOf("""{"urls":[]}""", """{"urls":[null,{}]}""", """{"storeHouse":"broken"}""",
            """{"urls":[{"name":"旧","url":"https://example.org/"}]}""")) {
            val result = SubscriptionImport.parse(json, setOf("https://example.org/"))
            assertTrue(json, result is SubscriptionImport.Rejected)
        }
    }

    @Test
    fun rejectsOversizeResponseEvenWithoutContentLength() {
        val data = Buffer().write(ByteArray(8 * 1024 * 1024 + 1))
        ResponseBody.create(null, -1L, data).use { body ->
            val result = SubscriptionImport.read(body, "https://example.org/", emptySet())
            assertTrue(result is SubscriptionImport.Rejected && result.reason == SubscriptionImport.Failure.TOO_LARGE)
        }
    }
}

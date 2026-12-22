package com.wired.scripture

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StorageRegressionTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase("wired_v2.db")
        context.deleteDatabase("chemandu.db")
        context.deleteDatabase("babel_library.db")
        File(context.filesDir, "chemandu_media").deleteRecursively()
    }

    @After
    fun tearDown() {
        context.deleteDatabase("wired_v2.db")
        context.deleteDatabase("chemandu.db")
        context.deleteDatabase("babel_library.db")
        context.getDir("chemandu_media", Context.MODE_PRIVATE).deleteRecursively()
    }

    @Test
    fun journalEntrySurvivesStoreRecreationAndIsNotStoredAsPlaintext() {
        val store = JournalStore(context)
        val secret = "fragmento privado de regressão"
        val id = store.save(
            title = "Teste local",
            body = secret,
            feelings = mapOf("mood" to "calm"),
            music = "silêncio"
        )

        val reopened = JournalStore(context)
        val restored = reopened.entries().single()
        assertEquals(id, restored.id)
        assertEquals(secret, restored.body)
        assertEquals("silêncio", restored.music)

        val encrypted = reopened.readableDatabase.rawQuery(
            "SELECT encrypted_payload FROM entries WHERE id=?",
            arrayOf(id)
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            cursor.getBlob(0)
        }
        assertFalse(String(encrypted, Charsets.UTF_8).contains(secret))
    }

    @Test
    fun journalEntryCanBeSavedWithoutMood() {
        val store = JournalStore(context)
        val id = store.save(
            title = "Un día sin etiqueta",
            body = "No siempre hace falta nombrar lo que siento.",
            feelings = emptyMap(),
            music = "silencio"
        )

        val restored = JournalStore(context).entries().single { it.id == id }
        assertTrue(restored.feelings.isEmpty())
    }

    @Test
    fun encryptedPhotoSurvivesStoreRecreation() {
        val store = JournalStore(context)
        val photo = byteArrayOf(0x11, 0x22, 0x33, 0x44, 0x55)
        val photoName = store.storePhoto(ByteArrayInputStream(photo))
        val id = store.save(
            title = "Com fotografia",
            body = "Teste de persistência da mídia.",
            feelings = mapOf("mood" to "quiet"),
            music = "Nada hoy",
            photos = listOf(photoName)
        )

        val reopened = JournalStore(context)
        val restored = reopened.entries().single { it.id == id }
        assertEquals(listOf(photoName), restored.photos)
        assertArrayEquals(photo, reopened.photoBytes(photoName))
    }

    @Test
    fun unreadableJournalEntryIsPreservedWhenDeletionIsAttempted() {
        val store = JournalStore(context)
        val id = store.save(
            title = "Registro protegido",
            body = "Não deve ser apagado se não puder ser lido.",
            feelings = mapOf("mood" to "neutral"),
            music = "Nada hoy"
        )
        store.writableDatabase.execSQL(
            "UPDATE entries SET encrypted_payload=? WHERE id=?",
            arrayOf(byteArrayOf(1, 2, 3), id)
        )

        var failedSafely = false
        try {
            store.delete(id)
        } catch (_: IllegalStateException) {
            failedSafely = true
        }
        assertTrue("A exclusão de um registro ilegível deve ser recusada.", failedSafely)
        val rowStillExists = store.readableDatabase.rawQuery(
            "SELECT 1 FROM entries WHERE id=?",
            arrayOf(id)
        ).use { it.moveToFirst() }
        assertTrue("O registro original deve continuar no banco.", rowStillExists)
    }

    @Test
    fun encryptedPayloadRejectsTampering() {
        val encrypted = JournalCrypto.encrypt("conteúdo confidencial")
        encrypted[encrypted.lastIndex] = (encrypted.last().toInt() xor 0x01).toByte()
        var rejected = false
        try {
            JournalCrypto.decrypt(encrypted)
        } catch (_: Exception) {
            rejected = true
        }
        assertTrue("AES-GCM deve rejeitar conteúdo adulterado.", rejected)
    }

    @Test
    fun babelBookSurvivesStoreRecreation() {
        val store = BabelStore(context)
        val finishedAt = System.currentTimeMillis()
        val book = BabelBook(
            id = "regression-book",
            title = "Livro de teste",
            author = "Autoria de teste",
            rating = 5,
            review = "Registro de regressão.",
            status = "COMPLETED",
            startedAt = finishedAt - 86_400_000L,
            finishedAt = finishedAt,
            cover = byteArrayOf(7, 8, 9)
        )
        store.save(book)

        val restored = BabelStore(context).books().single()
        assertEquals(book.id, restored.id)
        assertEquals(book.title, restored.title)
        assertEquals(book.rating, restored.rating)
        assertEquals(book.review, restored.review)
        assertEquals(book.status, restored.status)
        assertArrayEquals(book.cover, restored.cover)
    }

    @Test
    fun archiveSchemaUpgradeIsAdditiveAndKeepsExistingFavorites() {
        val path = context.getDatabasePath("wired_v2.db")
        path.parentFile?.mkdirs()
        val old = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(path, null)
        old.execSQL("CREATE TABLE favorites(id INTEGER PRIMARY KEY, verse_reference TEXT NOT NULL, created_at INTEGER NOT NULL)")
        old.execSQL("INSERT INTO favorites(verse_reference,created_at) VALUES('John 1:1',123)")
        old.version = 1
        old.close()

        val upgraded = WiredDatabase(context).readableDatabase
        val count = upgraded.rawQuery("SELECT COUNT(*) FROM favorites", null).use { it.moveToFirst(); it.getInt(0) }
        val archiveTable = upgraded.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name='archive_entities'", null).use { it.moveToFirst() }
        val memoryMembership = upgraded.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name='archive_memory_nodes'", null).use { it.moveToFirst() }
        assertEquals(1, count)
        assertTrue(archiveTable)
        assertTrue(memoryMembership)
        assertEquals(WiredDatabase.DATABASE_VERSION, upgraded.version)
    }

    @Test
    fun journalMoodCategoriesAreExactAndLegacyNostalgiaRemainsReadable() {
        assertEquals(13, JournalMoods.categories.size)
        assertEquals(1, JournalMoods.categories.count { it == "Nostálgico" })
        assertFalse(JournalMoods.categories.contains("Con nostalgia"))
        assertTrue(JournalMoods.categories.contains("Melancolía"))
        assertEquals("Nostálgico", JournalMoods.displayName("Con nostalgia"))

        val store = JournalStore(context)
        val id = store.save("Recuerdo", "Un día de otra época.", feelings = mapOf("Con nostalgia" to "normal"), music = "Nada hoy")
        assertEquals("normal", JournalStore(context).entries().single { it.id == id }.feelings["Con nostalgia"])
    }

    @Test
    fun archiveCreatesMultiplePersonalEntitiesAndEncryptedNotes() {
        val store = ArchiveStore(context)
        val first = store.saveEntity("IDEA", "Layer one", source = "personal")
        val second = store.saveEntity("PERSON", "Rafael Barrett", source = "personal")
        assertNotEquals(first, second)
        assertTrue(store.addRelation(first, second, "inspirado por"))
        assertEquals("Rafael Barrett", store.relations(first).single().second.name)
        store.savePrivateNote(first, "Una anotación privada")
        assertEquals("Una anotación privada", store.privateNotes(first).single().second)
        val blob = WiredDatabase(context).readableDatabase.rawQuery("SELECT encrypted_payload FROM archive_notes WHERE entity_id=?", arrayOf(first)).use { it.moveToFirst(); it.getBlob(0) }
        assertFalse(String(blob, Charsets.UTF_8).contains("Una anotación privada"))
    }

    @Test
    fun letterboxdCsvImportHandlesQuotedCommasAndDeduplicatesWatchHistory() {
        val store = ArchiveStore(context)
        val csv = "Date,Name,Year,Letterboxd URI,Rating,Rewatch,Tags,Review\n" +
            "2024-02-03,\"Film, The\",1999,https://letterboxd.com/film/example/,4.5,No,late-night,\"A quote, with commas\"\n"
        val importer = LetterboxdImporter(store)
        val first = importer.importCsv(ByteArrayInputStream(csv.toByteArray()), "diary.csv")
        val second = importer.importCsv(ByteArrayInputStream(csv.toByteArray()), "diary.csv")
        assertEquals(1, first.added)
        assertEquals(1, second.duplicates)
        val film = store.films().single()
        assertEquals("Film, The", film.title)
        assertEquals("A quote, with commas", film.review)
        assertEquals(4.5, film.rating!!, 0.01)
        assertTrue("Las películas importadas no deben aparecer solas en MEMORY.", store.memorySearch("Film, The").isEmpty())
        store.includeFilmInMemory(film.entityId)
        assertEquals("Film, The", store.memorySearch("Film, The").single().name)
    }

    @Test
    fun musicFolderStoresAndRemovesMusicBrainzSelectionsWithoutDeletingArchiveEntity() {
        val store = ArchiveStore(context)
        val id = store.saveEntity("RECORDING", "Prueba sonora", "Artista", "musicbrainz", "recording-1")
        store.saveMusic(id, "Artista", "Disco")
        assertEquals(id, store.musicFolder().single().id)
        store.removeFromMusicFolder(id)
        assertTrue(store.musicFolder().isEmpty())
        assertEquals("Prueba sonora", store.entities().single { it.id == id }.name)
    }

    @Test
    fun letterboxdRssParsesItemsAndTerminalRejectsShellCommands() {
        val xml = """<?xml version="1.0"?><rss><channel><item><title>Film log</title><link>https://letterboxd.com/user/film/</link><guid>entry-1</guid><pubDate>Sun, 01 Jan 2025 10:00:00 GMT</pubDate></item></channel></rss>"""
        val item = LetterboxdRss.parse(ByteArrayInputStream(xml.toByteArray())).single()
        assertEquals("Film log", item.title)
        assertEquals("entry-1", item.guid)
        assertEquals("MEMORY", TerminalCommands.dispatch("open memory").route)
        assertTrue(TerminalCommands.dispatch("del /s").message.contains("No se ejecutó nada"))
        assertEquals("safe query", TerminalCommands.dispatch("search safe query").query)
    }

    @Test
    fun portableBackupIsPassphraseProtectedAndRestoresDiaryPhotosAndArchive() {
        val archive = ArchiveStore(context)
        val node = archive.saveEntity("IDEA", "A private connection")
        archive.savePrivateNote(node, "Una nota local confidencial")
        archive.createTimeCapsule("Mensaje para después", System.currentTimeMillis() + 86_400_000L)
        val journal = JournalStore(context)
        val photo = journal.storePhoto(ByteArrayInputStream(byteArrayOf(1, 3, 3, 7)))
        val id = journal.save("Fragmento", "El contenido sigue cifrado.", feelings = emptyMap(), music = "Nada hoy", photos = listOf(photo))

        val bytes = ByteArrayOutputStream()
        PortableBackup.export(context, bytes, "frase privada segura".toCharArray())
        val encryptedBackup = bytes.toByteArray()
        assertFalse(String(encryptedBackup, Charsets.UTF_8).contains("El contenido sigue cifrado"))
        assertFalse(String(encryptedBackup, Charsets.UTF_8).contains("Una nota local confidencial"))

        context.deleteDatabase("wired_v2.db")
        context.deleteDatabase("chemandu.db")
        context.deleteDatabase("babel_library.db")
        File(context.filesDir, "chemandu_media").deleteRecursively()
        var rejected = false
        try { PortableBackup.restore(context, ByteArrayInputStream(encryptedBackup), "frase incorrecta".toCharArray()) }
        catch (_: Exception) { rejected = true }
        assertTrue("Una frase incorrecta no debe abrir el respaldo.", rejected)

        val report = PortableBackup.restore(context, ByteArrayInputStream(encryptedBackup), "frase privada segura".toCharArray())
        assertEquals(1, report.journalAdded)
        val restored = JournalStore(context).entries().single { it.id == id }
        assertEquals("El contenido sigue cifrado.", restored.body)
        assertArrayEquals(byteArrayOf(1, 3, 3, 7), JournalStore(context).photoBytes(restored.photos.single()))
        val restoredNode = ArchiveStore(context).entities().single { it.name == "A private connection" }
        assertEquals("Una nota local confidencial", ArchiveStore(context).privateNotes(restoredNode.id).single().second)
        assertEquals(1, ArchiveStore(context).timeCapsules(includeLocked = true).size)
    }
}

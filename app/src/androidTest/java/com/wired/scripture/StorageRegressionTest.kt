package com.wired.scripture

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import java.io.ByteArrayInputStream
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
        context.deleteDatabase("chemandu.db")
        context.deleteDatabase("babel_library.db")
        File(context.filesDir, "chemandu_media").deleteRecursively()
    }

    @After
    fun tearDown() {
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
}

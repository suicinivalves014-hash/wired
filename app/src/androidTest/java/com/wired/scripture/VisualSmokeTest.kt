package com.wired.scripture

import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import androidx.test.platform.app.InstrumentationRegistry
import android.content.Context
import android.content.ContentValues
import android.provider.MediaStore
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VisualSmokeTest {
    @Test
    fun capturePrimaryScreensAndDiaryMoodSelector() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        app.getSharedPreferences("wired_settings", Context.MODE_PRIVATE).edit().putBoolean("chemandu_daily_enabled", false).commit()
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        assertEquals(
            "https://gutendex.com/books/?search=Cien%20a%C3%B1os%20de%20soledad",
            CatalogIntegrations.searchUrl("gutendex", "Cien años de soledad")
        )
        assertEquals(
            "https://musicbrainz.org/ws/2/artist/?query=Soda%20Stereo&fmt=json&limit=20",
            CatalogIntegrations.searchUrl("musicbrainz", "Soda Stereo")
        )

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertNotNull(device.wait(Until.findObject(By.text("PRESENT DAY... PRESENT TIME.")), 5_000))
            capture(device, app, "01-home")
            tap(device, "la_palabra.txt")
            assertNotNull(device.findObject(By.desc("la_palabra.txt, área abierta")))
            capture(device, app, "02-la-palabra")
            tap(device, "BABEL")
            assertNotNull(device.findObject(By.desc("BABEL, área abierta")))
            capture(device, app, "03-books")
            tap(device, "INVESTIGACIÓN"); capture(device, app, "04-research")
            tap(device, "DOMINIO PÚBLICO"); capture(device, app, "05-public-domain")
            assertTrue("El catálogo externo debe quedar disponible.", device.hasObject(By.text("ABRIR CATÁLOGO DE PROJECT GUTENBERG")))
            assertTrue("No debe mostrarse la búsqueda interna anterior.", !device.hasObject(By.text("⌕  BUSCAR LIBROS")))
            tap(device, "ARCHIVE"); capture(device, app, "06-sound")
            tap(device, "MI MÚSICA"); assertTrue(device.hasObject(By.textContains("CARPETA MUSICAL"))); capture(device, app, "07-music-folder")
            tap(device, "DESCUBRIR"); assertTrue(device.hasObject(By.textContains("DESCUBRIR MÚSICA"))); capture(device, app, "08-music-discovery")
            tap(device, "BUSCAR"); device.waitForIdle()
            tap(device, "CINE"); capture(device, app, "09-cinema")
            tap(device, "MEMORY"); capture(device, app, "10-memory")
            tap(device, ">_"); capture(device, app, "11-terminal")
            assertNotNull(device.wait(Until.findObject(By.desc("Configuración")), 3_000))
            device.findObject(By.desc("Configuración")).click(); capture(device, app, "12-settings")

            scenario.onActivity { activity ->
                val authenticated = MainActivity::class.java.getDeclaredField("chemanduAuthenticated").apply { isAccessible = true }
                authenticated.setBoolean(activity, true)
                MainActivity::class.java.getDeclaredMethod("showTab", String::class.java).apply { isAccessible = true }.invoke(activity, "chemandu.exe")
            }
            device.waitForIdle()
            capture(device, app, "13-journal")
            tapContains(device, "ESCRIBIR UN FRAGMENTO")
            assertNotNull("No se abrió el editor del diario.", device.wait(Until.findObject(By.textContains("Título del fragmento")), 4_000))
            repeat(3) {
                device.swipe(device.displayWidth / 2, (device.displayHeight * 0.82f).toInt(), device.displayWidth / 2, (device.displayHeight * 0.32f).toInt(), 12)
                device.waitForIdle()
            }
            assertNotNull("El selector de ánimos no aparece en el editor.", device.wait(Until.findObject(By.textContains("Alegría")), 3_000))
            capture(device, app, "14-journal-moods")
        }
    }

    private fun tap(device: UiDevice, text: String) {
        val item = device.wait(Until.findObject(By.text(text)), 5_000)
        assertNotNull("No se encontró el control '$text'.", item)
        item!!.click()
        device.waitForIdle()
    }

    private fun tapContains(device: UiDevice, text: String) {
        val item = device.wait(Until.findObject(By.textContains(text)), 5_000)
        assertNotNull("No se encontró el control que contiene '$text'.", item)
        item!!.click()
        device.waitForIdle()
    }

    private fun capture(device: UiDevice, context: Context, name: String) {
        device.waitForIdle()
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        assertNotNull("No se pudo capturar $name.", bitmap)
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "$name.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/WIRED")
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        assertNotNull("No se pudo guardar $name en la galería de prueba.", uri)
        try {
            context.contentResolver.openOutputStream(uri!!).use { output ->
                assertNotNull(output)
                assertTrue("No se pudo codificar $name.", bitmap!!.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, output!!))
            }
        } finally { bitmap!!.recycle() }
    }
}

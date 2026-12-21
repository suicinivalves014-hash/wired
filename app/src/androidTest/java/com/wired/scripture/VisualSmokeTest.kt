package com.wired.scripture

import android.graphics.Bitmap
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import androidx.test.platform.app.InstrumentationRegistry
import android.content.Context
import java.io.File
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VisualSmokeTest {
    @Test
    fun capturePrimaryScreensAndDiaryMoodSelector() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        app.getSharedPreferences("wired_settings", Context.MODE_PRIVATE).edit().putBoolean("chemandu_daily_enabled", false).commit()
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val output = File(app.cacheDir, "wired-visual").apply { mkdirs() }

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertNotNull(device.wait(Until.findObject(By.text("PRESENT DAY... PRESENT TIME.")), 5_000))
            capture(device, output, "01-home")
            tap(device, "READ"); capture(device, output, "02-read")
            tap(device, "BABEL"); capture(device, output, "03-books")
            tap(device, "INVESTIGACIÓN"); capture(device, output, "04-research")
            tap(device, "DOMINIO PÚBLICO"); capture(device, output, "05-public-domain")
            tap(device, "ARCHIVE"); capture(device, output, "06-sound")
            tap(device, "CINE"); capture(device, output, "07-cinema")
            tap(device, "MEMORY"); capture(device, output, "08-memory")
            tap(device, ">_"); capture(device, output, "09-terminal")
            assertNotNull(device.wait(Until.findObject(By.desc("Configuración")), 3_000))
            device.findObject(By.desc("Configuración")).click(); capture(device, output, "10-settings")

            scenario.onActivity { activity ->
                val authenticated = MainActivity::class.java.getDeclaredField("chemanduAuthenticated").apply { isAccessible = true }
                authenticated.setBoolean(activity, true)
                MainActivity::class.java.getDeclaredMethod("showTab", String::class.java).apply { isAccessible = true }.invoke(activity, "chemandu.exe")
            }
            device.waitForIdle()
            capture(device, output, "11-journal")
            tapContains(device, "ESCRIBIR UN FRAGMENTO")
            capture(device, output, "12-journal-moods")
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

    private fun capture(device: UiDevice, output: File, name: String) {
        device.waitForIdle()
        val bitmap = device.takeScreenshot() ?: throw AssertionError("No se pudo capturar $name.")
        File(output, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}


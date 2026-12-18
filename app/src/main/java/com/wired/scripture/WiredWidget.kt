package com.wired.scripture

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.defaultWeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.glance.unit.dp
import androidx.glance.unit.sp
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val bg = android.graphics.Color.rgb(5, 10, 9)
private val green = android.graphics.Color.rgb(139, 222, 181)
private val dim = android.graphics.Color.rgb(86, 137, 113)
private val pale = android.graphics.Color.rgb(220, 238, 228)

class WiredDailyWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val today = LocalDate.now()
        val verse = DailyVerse.forDate(context, today)
        val time = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault()))
        val date = today.format(DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.getDefault()))
        provideContent {
            Column(
                modifier = GlanceModifier.fillMaxSize().background(ColorProvider(bg)).padding(12.dp),
                verticalAlignment = Alignment.Vertical.Top,
                horizontalAlignment = Alignment.Horizontal.Start
            ) {
                Row(verticalAlignment = Alignment.Vertical.CenterVertically) {
                    Text("THE WIRED", style = TextStyle(color = ColorProvider(green), fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace))
                    Spacer(GlanceModifier.defaultWeight())
                    Text("● ONLINE", style = TextStyle(color = ColorProvider(dim), fontSize = 8.sp, fontFamily = FontFamily.Monospace))
                }
                Spacer(GlanceModifier.height(7.dp))
                Text(time, style = TextStyle(color = ColorProvider(pale), fontSize = 34.sp, fontFamily = FontFamily.Monospace))
                Text(date, style = TextStyle(color = ColorProvider(dim), fontSize = 9.sp, fontFamily = FontFamily.Monospace))
                Spacer(GlanceModifier.height(7.dp))
                Text("DAILY SCRIPTURE // ${today.dayOfYear.toString().padStart(3, '0')}", style = TextStyle(color = ColorProvider(green), fontSize = 8.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace))
                Spacer(GlanceModifier.height(4.dp))
                Text(verse.text, style = TextStyle(color = ColorProvider(pale), fontSize = 11.sp, fontWeight = FontWeight.Medium))
                Spacer(GlanceModifier.height(4.dp))
                Text(verse.reference, style = TextStyle(color = ColorProvider(green), fontSize = 9.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace))
            }
        }
    }
}

class WiredWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WiredDailyWidget()
}

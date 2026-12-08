package com.purrsi.feature.control

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.usage.NetworkStatsManager
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationManager
import android.net.ConnectivityManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.AlarmClock
import android.provider.CalendarContract
import com.purrsi.R
import com.purrsi.data.PurrsiPreferences
import com.purrsi.data.PurrsiPose
import com.purrsi.diag.DexDiagLog
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * v14.2 — calendar events, step counter, location reminders, battery / storage / data, alarms.
 * All on the phone and free.
 */
object DexLife {
    private fun fa(c: Context) = DexPhoneOut.isFa(c)
    private fun t(c: Context, fa: String, en: String) = if (fa(c)) fa else en
    private fun n(c: Context, s: String) = if (fa(c)) DexPhoneControl.faDigits(s) else s
    private fun open(c: Context, i: Intent): Boolean = runCatching { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }.getOrDefault(false)
    private const val PREFS = "purr_phone_access"
    private fun p(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val faWeek = mapOf(
        java.time.DayOfWeek.SATURDAY to "شنبه", java.time.DayOfWeek.SUNDAY to "یکشنبه", java.time.DayOfWeek.MONDAY to "دوشنبه",
        java.time.DayOfWeek.TUESDAY to "سه‌شنبه", java.time.DayOfWeek.WEDNESDAY to "چهارشنبه", java.time.DayOfWeek.THURSDAY to "پنجشنبه", java.time.DayOfWeek.FRIDAY to "جمعه"
    )

    /** «فردا (یکشنبه) ساعت ۱۷:۰۰» — pure. */
    fun whenText(isFa: Boolean, day: LocalDate, time: LocalTime?, today: LocalDate): String {
        val rel = when (day) {
            today -> if (isFa) "امروز" else "today"
            today.plusDays(1) -> if (isFa) "فردا" else "tomorrow"
            today.plusDays(2) -> if (isFa) "پس‌فردا" else "the day after tomorrow"
            else -> day.toString()
        }
        val wd = if (isFa) faWeek[day.dayOfWeek] else day.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }
        val tm = time?.let { String.format(Locale.US, "%02d:%02d", it.hour, it.minute) }
        val s = if (isFa) "$rel ($wd)" + (tm?.let { " ساعت $it" } ?: " (تمام روز)") else "$rel ($wd)" + (tm?.let { " at $it" } ?: " (all day)")
        return if (isFa) DexPhoneControl.faDigits(s) else s
    }

    // ------------------------------------------------------------------ calendar (write)

    /** EVENT_ADD "title|yyyy-MM-dd|HH:mm|minutes" — asks with «اضافه کن» / «لغو» before writing. */
    fun addEvent(c: Context, payload: String): String {
        val parts = payload.split('|')
        val title = parts.getOrNull(0).orEmpty().ifBlank { t(c, "جلسه", "Event") }
        val day = runCatching { LocalDate.parse(parts.getOrNull(1)) }.getOrNull() ?: LocalDate.now()
        val time = parts.getOrNull(2)?.takeIf { it.isNotBlank() }?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
        val minutes = parts.getOrNull(3)?.toIntOrNull()?.coerceIn(5, 24 * 60) ?: 60
        val zone = ZoneId.systemDefault()
        val allDay = time == null
        val start = time?.let { day.atTime(it).atZone(zone).toInstant().toEpochMilli() } ?: day.atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli()
        val end = if (allDay) start + 86_400_000L else start + minutes * 60_000L
        val whenS = whenText(fa(c), day, time, LocalDate.now())
        val canWrite = DexPhoneControl.has(c, Manifest.permission.WRITE_CALENDAR) && DexPhoneControl.has(c, Manifest.permission.READ_CALENDAR)
        if (!canWrite) {
            val perms = listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
            if (!DexPhoneControl.askedBefore(c, Manifest.permission.WRITE_CALENDAR)) {
                DexPermissionActivity.launch(c, perms.filterNot { DexPhoneControl.has(c, it) }, "EVENT_ADD", payload)
                return t(c, "برای نوشتن در تقویم یک بار اجازه لازم است…", "Writing to the calendar needs a one-time permission…")
            }
            // no permission → the calendar app opens with everything filled in; the user presses save
            val i = Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
                .putExtra(CalendarContract.Events.TITLE, title)
                .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end)
                .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, allDay)
            open(c, i)
            return t(c, "📅 «$title» — $whenS: در تقویم «ذخیره» را بزنید.", "📅 \"$title\" — $whenS: press Save in the calendar.")
        }
        DexConfirm.ask(c, 47133, t(c, "📅 «$title» را به تقویم اضافه کنم؟", "📅 Add \"$title\" to your calendar?"), whenS, t(c, "اضافه کن", "Add")) { cc ->
            val ok = insertEvent(cc, title, start, end, allDay)
            DexDiagLog.record("LIFE", "event added=$ok")
            DexPhoneOut.toast(cc, if (ok) (if (fa(cc)) "📅 به تقویم اضافه شد" else "📅 Added to your calendar") else (if (fa(cc)) "اضافه نشد" else "Couldn't add it"))
        }
        return t(c, "📅 «$title» — $whenS. در اعلان «اضافه کن» را بزنید.", "📅 \"$title\" — $whenS. Tap Add in the notification.")
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun insertEvent(c: Context, title: String, start: Long, end: Long, allDay: Boolean): Boolean = runCatching {
        var calId = -1L
        c.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars.IS_PRIMARY, CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.VISIBLE),
            null, null, null
        )?.use { cur ->
            var best = -1
            while (cur.moveToNext()) {
                val level = cur.getInt(2)
                if (level < CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR) continue
                val score = (if (cur.getInt(1) == 1) 2 else 0) + (if (cur.getInt(3) == 1) 1 else 0)
                if (score > best) { best = score; calId = cur.getLong(0) }
            }
        }
        if (calId < 0) return false
        val v = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calId)
            put(CalendarContract.Events.TITLE, title)
            put(CalendarContract.Events.DTSTART, start)
            put(CalendarContract.Events.DTEND, end)
            put(CalendarContract.Events.ALL_DAY, if (allDay) 1 else 0)
            put(CalendarContract.Events.EVENT_TIMEZONE, if (allDay) "UTC" else TimeZone.getDefault().id)
        }
        val uri = c.contentResolver.insert(CalendarContract.Events.CONTENT_URI, v) ?: return false
        val id = uri.lastPathSegment?.toLongOrNull() ?: return true
        if (!allDay) runCatching {
            c.contentResolver.insert(CalendarContract.Reminders.CONTENT_URI, ContentValues().apply {
                put(CalendarContract.Reminders.EVENT_ID, id); put(CalendarContract.Reminders.MINUTES, 15)
                put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
            })
        }
        true
    }.getOrDefault(false)

    // ------------------------------------------------------------------ steps

    /** Pure: steps today from the since-boot counter (handles a new day and a reboot). Returns (base, day). */
    fun stepBase(prevDay: String?, prevBase: Float, prevLast: Float, counter: Float, today: String): Pair<Float, String> = when {
        prevDay != today -> (if (prevLast in 0.1f..counter) prevLast else counter) to today
        counter < prevBase -> 0f to today // the phone rebooted (the counter restarts at 0)
        else -> prevBase to today
    }

    private var stepListener: SensorEventListener? = null

    fun recordSteps(c: Context, counter: Float) {
        val pr = p(c)
        val today = LocalDate.now().toString()
        val (base, day) = stepBase(pr.getString("steps_day", null), pr.getFloat("steps_base", 0f), pr.getFloat("steps_last", 0f), counter, today)
        pr.edit().putString("steps_day", day).putFloat("steps_base", base).putFloat("steps_last", counter).putLong("steps_at", System.currentTimeMillis()).apply()
    }

    fun stepsToday(c: Context): Int? {
        val pr = p(c)
        if (pr.getString("steps_day", null) != LocalDate.now().toString()) return null
        return (pr.getFloat("steps_last", 0f) - pr.getFloat("steps_base", 0f)).toInt().coerceAtLeast(0)
    }

    fun stepPermOk(c: Context) = Build.VERSION.SDK_INT < 29 || DexPhoneControl.has(c, Manifest.permission.ACTIVITY_RECOGNITION)

    /** Starts the (batched, low-power) step counter once per process; called by the overlay service and by «چند قدم». */
    fun ensureSteps(c0: Context) {
        val c = c0.applicationContext
        if (stepListener != null || !stepPermOk(c) || !DexPhoneControl.enabled(c, PhoneGroup.LIFE)) return
        val sm = c.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        val sensor = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) ?: return
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent?) { e?.values?.firstOrNull()?.let { runCatching { recordSteps(c, it) } } }
            override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit
        }
        if (runCatching { sm.registerListener(l, sensor, SensorManager.SENSOR_DELAY_NORMAL, 5 * 60 * 1_000_000) }.getOrDefault(false)) {
            stepListener = l
            DexDiagLog.record("LIFE", "step counter on")
        }
    }

    fun hasStepSensor(c: Context) = (c.getSystemService(Context.SENSOR_SERVICE) as? SensorManager)?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null

    fun steps(c: Context): String {
        if (!hasStepSensor(c)) return t(c, "این گوشی حسگر گام‌شمار ندارد.", "This phone has no step sensor.")
        if (Build.VERSION.SDK_INT >= 29) {
            DexPhoneControl.needPermsPublic(c, listOf(Manifest.permission.ACTIVITY_RECOGNITION), "STEPS", "", t(c, "فعالیت بدنی", "physical activity"))
                .takeIf { it.isNotEmpty() }?.let { return it }
        }
        val wasOn = stepListener != null
        ensureSteps(c)
        val s = stepsToday(c)
        if (s == null || !wasOn && s == 0) return t(c, "👣 گام‌شمار از همین حالا روشن شد و قدم‌ها را می‌شمارد؛ کمی بعد دوباره بپرسید.",
            "👣 The step counter is on now and counting — ask again a bit later.")
        val km = s * 0.75 / 1000.0
        val kcal = (s * 0.04).toInt()
        val kmS = String.format(Locale.US, "%.1f", km)
        return t(c, "👣 امروز ${n(c, "%,d".format(Locale.US, s)).replace(',', '٬')} قدم راه رفته‌اید (حدود ${n(c, kmS).replace('.', '٫')} کیلومتر، ${n(c, kcal.toString())} کالری).",
            "👣 ${"%,d".format(Locale.US, s)} steps today (about $kmS km, $kcal kcal).")
    }

    // ------------------------------------------------------------------ places & location reminders

    private val HOME = setOf("خونه", "خانه", "منزل", "خونمون", "خونه ما", "home", "house", "my home")
    private val WORK = setOf("کار", "محل کار", "سر کار", "سرکار", "اداره", "دفتر", "شرکت", "work", "office", "the office", "my office")

    /** Pure: «خانه» / «منزل» / home → "home", «سر کار» / office → "work", anything else as said. */
    fun placeKey(name: String): String {
        val s = name.trim().lowercase().removePrefix("the ").removePrefix("my ")
        return when (s) { in HOME -> "home"; in WORK -> "work"; else -> s }
    }

    fun placeLabel(c: Context, key: String) = when (key) { "home" -> t(c, "خانه", "home"); "work" -> t(c, "محل کار", "work"); else -> key }

    private fun places(c: Context): JSONObject = runCatching { JSONObject(p(c).getString("places", "{}")!!) }.getOrDefault(JSONObject())

    @Suppress("MissingPermission")
    private fun lastLocation(c: Context): Location? {
        val lm = c.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        var best: Location? = null
        for (prov in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)) {
            val l = runCatching { lm.getLastKnownLocation(prov) }.getOrNull() ?: continue
            if (best == null || l.time > best.time) best = l
        }
        return best
    }

    fun placeSave(c: Context, name: String): String {
        DexPhoneControl.needPermsPublic(c, listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), "PLACE_SAVE", name, t(c, "مکان", "location"))
            .takeIf { it.isNotEmpty() }?.let { return it }
        val loc = lastLocation(c) ?: return t(c, "📍 مکان گوشی هنوز معلوم نیست؛ «مکان» را روشن کنید و چند ثانیه بعد دوباره بگویید.", "📍 No location yet — turn on Location and try again.")
        val key = placeKey(name)
        val all = places(c).put(key, JSONObject().put("lat", loc.latitude).put("lng", loc.longitude).put("at", System.currentTimeMillis()))
        p(c).edit().putString("places", all.toString()).apply()
        DexDiagLog.record("LIFE", "place saved")
        return t(c, "📍 «${placeLabel(c, key)}» ذخیره شد. حالا می‌توانید بگویید «وقتی رسیدم ${placeLabel(c, key)} یادم بنداز …».",
            "📍 Saved \"${placeLabel(c, key)}\". Now you can say \"when I get ${placeLabel(c, key)}, remind me to …\".")
    }

    const val ACTION_GEO = "app.purrsi.GEO"
    private const val RADIUS_M = 150f

    private fun geoList(c: Context): JSONArray = runCatching { JSONArray(p(c).getString("geo", "[]")!!) }.getOrDefault(JSONArray())
    private fun saveGeo(c: Context, a: JSONArray) = p(c).edit().putString("geo", a.toString()).apply()

    private fun geoPi(c: Context, id: Long, create: Boolean = true): PendingIntent? = PendingIntent.getBroadcast(
        c, (id % 100_000).toInt() + 48_000, Intent(c, DexGeoReceiver::class.java).setAction(ACTION_GEO).putExtra("id", id),
        (if (create) PendingIntent.FLAG_UPDATE_CURRENT else PendingIntent.FLAG_NO_CREATE) or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
    )

    @Suppress("MissingPermission")
    private fun arm(c: Context, o: JSONObject) {
        val lm = c.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val pi = geoPi(c, o.getLong("id")) ?: return
        runCatching { lm.addProximityAlert(o.getDouble("lat"), o.getDouble("lng"), RADIUS_M, -1L, pi) }
            .onFailure { DexDiagLog.record("LIFE", "geo arm failed ${it.javaClass.simpleName}") }
    }

    /** GEO_REMIND "place|ARRIVE|text" / "place|LEAVE|text". */
    fun geoRemind(c: Context, payload: String): String {
        val parts = payload.split('|')
        val key = placeKey(parts.getOrNull(0).orEmpty())
        val leave = parts.getOrNull(1) == "LEAVE"
        val text = parts.drop(2).joinToString("|").trim().ifBlank { t(c, "یادآور", "Reminder") }
        val place = places(c).optJSONObject(key)
            ?: return t(c, "📍 «${placeLabel(c, key)}» را هنوز نمی‌شناسم. وقتی آنجا بودید بگویید «اینجا رو ${placeLabel(c, key)} ذخیره کن».",
                "📍 I don't know \"${placeLabel(c, key)}\" yet. When you're there, say \"save this place as ${placeLabel(c, key)}\".")
        val fg = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        DexPhoneControl.needPermsPublic(c, fg, "GEO_REMIND", payload, t(c, "مکان", "location")).takeIf { it.isNotEmpty() }?.let { return it }
        // v14.3.6 security (owner's choice): no "allow all the time" location — place reminders use foreground
        // location only, so they fire while Purrsi is in use (the reply says so)
        val id = System.currentTimeMillis()
        val here = lastLocation(c)
        val inside = here?.let { val d = FloatArray(1); Location.distanceBetween(it.latitude, it.longitude, place.getDouble("lat"), place.getDouble("lng"), d); d[0] < RADIUS_M } ?: false
        val o = JSONObject().put("id", id).put("place", key).put("lat", place.getDouble("lat")).put("lng", place.getDouble("lng"))
            .put("mode", if (leave) "LEAVE" else "ARRIVE").put("text", text.take(200)).put("needExit", !leave && inside)
        val all = geoList(c).put(o)
        saveGeo(c, all)
        arm(c, o)
        DexDiagLog.record("LIFE", "geo reminder ${o.getString("mode")} armed (inside=$inside)")
        val pl = placeLabel(c, key)
        val note = if (Build.VERSION.SDK_INT >= 29) t(c, "\n(وقتی پرسی باز است بررسی می‌شود؛ مکان «همیشه» لازم نیست.)", "\n(Checked while Purrsi is in use — no \"all the time\" location needed.)") else ""
        return (if (leave) t(c, "📍 باشه؛ وقتی از $pl بیرون رفتید یادتان می‌اندازم: «$text»", "📍 OK — when you leave $pl I'll remind you: \"$text\"")
        else t(c, "📍 باشه؛ وقتی به $pl رسیدید یادتان می‌اندازم: «$text»", "📍 OK — when you get to $pl I'll remind you: \"$text\"")) + note
    }

    fun geo(c: Context, what: String): String {
        val all = geoList(c)
        if (what == "CLEAR") {
            val lm = c.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            for (i in 0 until all.length()) runCatching { geoPi(c, all.getJSONObject(i).getLong("id"), false)?.let { lm.removeProximityAlert(it); it.cancel() } }
            saveGeo(c, JSONArray())
            return t(c, "📍 همهٔ یادآورهای مکانی پاک شدند.", "📍 All place reminders deleted.")
        }
        if (all.length() == 0) return t(c, "📍 یادآور مکانی ندارید.", "📍 You have no place reminders.")
        val lines = (0 until all.length()).joinToString("\n") { i ->
            val o = all.getJSONObject(i)
            val pl = placeLabel(c, o.getString("place"))
            if (o.getString("mode") == "LEAVE") t(c, "• وقتی از $pl بیرون رفتید: ${o.getString("text")}", "• When you leave $pl: ${o.getString("text")}")
            else t(c, "• وقتی به $pl رسیدید: ${o.getString("text")}", "• When you get to $pl: ${o.getString("text")}")
        }
        return t(c, "📍 یادآورهای مکانی:\n", "📍 Place reminders:\n") + lines
    }

    /** After a reboot / update the system forgets proximity alerts → arm them again. */
    fun rearmGeo(c: Context) {
        val all = geoList(c)
        if (all.length() == 0 || !DexPhoneControl.has(c, Manifest.permission.ACCESS_FINE_LOCATION)) return
        for (i in 0 until all.length()) runCatching { arm(c, all.getJSONObject(i)) }
    }

    internal fun onGeo(c: Context, id: Long, entering: Boolean) {
        val all = geoList(c)
        val keep = JSONArray()
        var fired: JSONObject? = null
        for (i in 0 until all.length()) {
            val o = all.getJSONObject(i)
            if (o.getLong("id") != id) { keep.put(o); continue }
            val arrive = o.getString("mode") == "ARRIVE"
            when {
                arrive && entering && o.optBoolean("needExit") -> keep.put(o) // still at the place from when it was set
                arrive && !entering && o.optBoolean("needExit") -> keep.put(o.put("needExit", false))
                arrive == entering -> fired = o
                else -> keep.put(o)
            }
        }
        saveGeo(c, keep)
        val f = fired ?: return
        runCatching {
            val lm = c.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            geoPi(c, id, false)?.let { lm.removeProximityAlert(it); it.cancel() }
        }
        val text = f.getString("text")
        DexDiagLog.record("LIFE", "geo reminder fired")
        val title = if (fa(c)) "📍 یادآور: $text" else "📍 Reminder: $text"
        runCatching {
            PurrsiPreferences.pushReminderOverlayAlert(c, title)
            PurrsiPreferences.triggerPoseFromApp(c, PurrsiPose.IDEA)
        }
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("purr_geo", if (fa(c)) "یادآور مکانی" else "Place reminders", NotificationManager.IMPORTANCE_HIGH))
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(c, "purr_geo") else @Suppress("DEPRECATION") Notification.Builder(c)
        runCatching {
            nm.notify((id % 10_000).toInt() + 47_200, b.setSmallIcon(R.drawable.ic_qs_purrsi).setContentTitle(title)
                .setContentText(placeLabel(c, f.getString("place"))).setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).build())
        }
    }

    // ------------------------------------------------------------------ battery / storage / data

    fun battery(c: Context): String {
        val bm = c.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val st = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 }
            ?: st?.let { (it.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100) / it.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1) } ?: -1
        val status = st?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val temp = (st?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1).takeIf { it > 0 }?.let { it / 10 }
        val health = when (st?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1)) {
            BatteryManager.BATTERY_HEALTH_GOOD -> t(c, "خوب", "good")
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> t(c, "داغ شده!", "overheating!")
            BatteryManager.BATTERY_HEALTH_DEAD -> t(c, "خراب", "dead")
            null, -1 -> null
            else -> t(c, "معمولی", "fair")
        }
        val toFull = if (charging && Build.VERSION.SDK_INT >= 28) bm.computeChargeTimeRemaining().takeIf { it > 0 }?.let { (it / 60_000L).toInt() } else null
        val sb = StringBuilder(t(c, "🔋 باتری ${n(c, level.toString())}٪", "🔋 Battery $level%"))
        sb.append(if (status == BatteryManager.BATTERY_STATUS_FULL) t(c, "، پر است", ", full") else if (charging) t(c, "، در حال شارژ", ", charging") else t(c, "، در حال شارژ نیست", ", not charging"))
        toFull?.let { m -> sb.append(if (m >= 60) t(c, "؛ حدود ${n(c, (m / 60).toString())} ساعت و ${n(c, (m % 60).toString())} دقیقه تا پر شدن", "; about ${m / 60} h ${m % 60} min to full")
            else t(c, "؛ حدود ${n(c, m.toString())} دقیقه تا پر شدن", "; about $m min to full")) }
        temp?.let { sb.append(t(c, "؛ دما ${n(c, it.toString())}°", "; ${it}°C")) }
        health?.let { sb.append(t(c, "؛ سلامت: $it", "; health: $it")) }
        return sb.toString()
    }

    /** Pure: «۲۳٫۴ گیگابایت از ۱۲۸ خالی است (۸۲٪ پر)». */
    fun storageText(isFa: Boolean, free: Long, total: Long): String {
        val gb = 1024.0 * 1024 * 1024
        val f = String.format(Locale.US, "%.1f", free / gb)
        val tt = String.format(Locale.US, "%.0f", total / gb)
        val used = if (total > 0) ((total - free) * 100 / total).toInt() else 0
        return if (isFa) DexPhoneControl.faDigits("💾 $f گیگابایت از $tt گیگابایت خالی است ($used٪ پر)").replace('.', '٫')
        else "💾 $f GB free of $tt GB ($used% used)"
    }

    fun storage(c: Context): String {
        val s = StatFs(Environment.getDataDirectory().path)
        return storageText(fa(c), s.availableBytes, s.totalBytes)
    }

    fun mb(isFa: Boolean, bytes: Long): String {
        val mb = bytes / (1024.0 * 1024)
        val s = if (mb >= 1024) String.format(Locale.US, "%.1f", mb / 1024) + (if (isFa) " گیگابایت" else " GB") else String.format(Locale.US, "%.0f", mb) + (if (isFa) " مگابایت" else " MB")
        return if (isFa) DexPhoneControl.faDigits(s).replace('.', '٫') else s
    }

    @Suppress("DEPRECATION")
    fun data(c: Context): String {
        if (!DexPhoneControl.hasUsageAccess(c)) {
            if (!DexPhoneControl.locked(c)) DexPhoneControl.openUsageAccess(c)
            return t(c, "برای مصرف اینترنت، یک بار اجازهٔ «آمار استفاده» را به پرسی بدهید.", "For data usage, allow Purrsi \"Usage access\" once.")
        }
        val nsm = c.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
        val start = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0) }.timeInMillis
        val now = System.currentTimeMillis()
        fun total(type: Int): Long? = runCatching { nsm.querySummaryForDevice(type, null, start, now).let { it.rxBytes + it.txBytes } }.getOrNull()
        val mobile = total(ConnectivityManager.TYPE_MOBILE)
        val wifi = total(ConnectivityManager.TYPE_WIFI)
        if (mobile == null && wifi == null) return t(c, "آمار مصرف اینترنت در دسترس نیست.", "Data usage isn't available.")
        val fa = fa(c)
        return t(c, "📶 مصرف امروز: داده همراه ${mb(fa, mobile ?: 0)}، وای‌فای ${mb(fa, wifi ?: 0)}", "📶 Today: mobile data ${mb(fa, mobile ?: 0)}, Wi-Fi ${mb(fa, wifi ?: 0)}")
    }

    // ------------------------------------------------------------------ alarms

    fun alarms(c: Context, payload: String): String {
        val op = payload.substringBefore('|')
        when (op) {
            "SHOW" -> {
                open(c, Intent(AlarmClock.ACTION_SHOW_ALARMS))
                return t(c, "⏰ فهرست زنگ‌ها را باز کردم.", "⏰ Opened your alarms.")
            }
            "DISMISS" -> {
                val tm = runCatching { LocalTime.parse(payload.substringAfter('|')) }.getOrNull()
                    ?: return t(c, "ساعت زنگ را نفهمیدم.", "I didn't get the alarm time.")
                val i = Intent(AlarmClock.ACTION_DISMISS_ALARM)
                    .putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_TIME)
                    .putExtra(AlarmClock.EXTRA_HOUR, tm.hour).putExtra(AlarmClock.EXTRA_MINUTES, tm.minute)
                    .putExtra(AlarmClock.EXTRA_IS_PM, tm.hour >= 12)
                val ts = String.format(Locale.US, "%02d:%02d", tm.hour, tm.minute)
                return if (open(c, i)) t(c, "⏰ خاموش کردن زنگ ساعت ${n(c, ts)} را به برنامهٔ ساعت سپردم (اگر پرسید، تأیید کنید).",
                    "⏰ Asked the clock app to turn off the $ts alarm (confirm if it asks).")
                else { open(c, Intent(AlarmClock.ACTION_SHOW_ALARMS)); t(c, "⏰ فهرست زنگ‌ها را باز کردم؛ زنگ ${n(c, ts)} را خاموش کنید.", "⏰ Opened your alarms — switch off the $ts one.") }
            }
        }
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val next = am.nextAlarmClock?.triggerTime ?: return t(c, "⏰ هیچ زنگی تنظیم نشده.", "⏰ No alarm is set.")
        val z = ZoneId.systemDefault()
        val dt = java.time.Instant.ofEpochMilli(next).atZone(z)
        return t(c, "⏰ زنگ بعدی: ", "⏰ Next alarm: ") + whenText(fa(c), dt.toLocalDate(), dt.toLocalTime(), LocalDate.now(z))
    }

    // ------------------------------------------------------------------ calls & contacts

    private fun fmtTime(c: Context, ms: Long): String {
        val d = Date(ms)
        val today = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        val s = if (SimpleDateFormat("yyyyMMdd", Locale.US).format(d) == today) SimpleDateFormat("HH:mm", Locale.US).format(d)
        else SimpleDateFormat("MM/dd HH:mm", Locale.US).format(d)
        return n(c, s)
    }

    @android.annotation.SuppressLint("MissingPermission")
    fun callLog(c: Context, what: String): String {
        DexPhoneControl.needPermsPublic(c, listOf(Manifest.permission.READ_CALL_LOG), "CALL_LOG", what, t(c, "تاریخچهٔ تماس", "call history"))
            .takeIf { it.isNotEmpty() }?.let { return it }
        val missed = what == "MISSED"
        val since = System.currentTimeMillis() - (if (missed) 48 else 24) * 3_600_000L
        val rows = ArrayList<String>()
        val sel = android.provider.CallLog.Calls.DATE + " > ?" + if (missed) " AND " + android.provider.CallLog.Calls.TYPE + " = " + android.provider.CallLog.Calls.MISSED_TYPE else ""
        c.contentResolver.query(
            android.provider.CallLog.Calls.CONTENT_URI,
            arrayOf(android.provider.CallLog.Calls.NUMBER, android.provider.CallLog.Calls.CACHED_NAME, android.provider.CallLog.Calls.TYPE, android.provider.CallLog.Calls.DATE),
            sel, arrayOf(since.toString()), android.provider.CallLog.Calls.DATE + " DESC"
        )?.use { cur ->
            while (cur.moveToNext() && rows.size < 8) {
                val who = cur.getString(1)?.takeIf { it.isNotBlank() } ?: cur.getString(0).orEmpty().ifBlank { t(c, "ناشناس", "unknown") }
                val type = when (cur.getInt(2)) {
                    android.provider.CallLog.Calls.MISSED_TYPE -> t(c, "بی‌پاسخ", "missed")
                    android.provider.CallLog.Calls.OUTGOING_TYPE -> t(c, "خروجی", "outgoing")
                    android.provider.CallLog.Calls.REJECTED_TYPE -> t(c, "رد شده", "declined")
                    else -> t(c, "ورودی", "incoming")
                }
                rows += "• $who — $type، ${fmtTime(c, cur.getLong(3))}"
            }
        }
        if (rows.isEmpty()) return if (missed) t(c, "📞 تماس بی‌پاسخی ندارید.", "📞 No missed calls.") else t(c, "📞 امروز تماسی نبوده.", "📞 No calls today.")
        return (if (missed) t(c, "📞 تماس‌های بی‌پاسخ:\n", "📞 Missed calls:\n") else t(c, "📞 تماس‌های اخیر:\n", "📞 Recent calls:\n")) + rows.joinToString("\n")
    }

    fun contactNumber(c: Context, who: String): String {
        DexPhoneControl.needPermsPublic(c, listOf(Manifest.permission.READ_CONTACTS), "CONTACT_NUM", who, t(c, "مخاطبین", "contacts"))
            .takeIf { it.isNotEmpty() }?.let { return it }
        val all = DexPhoneControl.contactsPublic(c)
        val name = DexControlIntents.bestContact(who, all.map { it.name }.distinct())
            ?: return t(c, "«$who» را در مخاطبین پیدا نکردم.", "I couldn't find \"$who\" in your contacts.")
        val nums = all.filter { it.name == name }.map { it.number.replace(" ", "") }.distinct().take(3)
        return t(c, "📇 شمارهٔ $name: ", "📇 $name: ") + nums.joinToString(t(c, " ، ", ", "))
    }

    @android.annotation.SuppressLint("MissingPermission")
    fun contactSave(c: Context, payload: String): String {
        val name = payload.substringBefore('|').trim()
        var number = payload.substringAfter('|', "").trim()
        if (number.isBlank()) {
            // «این شماره رو ذخیره کن» → the last caller who isn't in the contacts
            DexPhoneControl.needPermsPublic(c, listOf(Manifest.permission.READ_CALL_LOG), "CONTACT_SAVE", payload, t(c, "تاریخچهٔ تماس", "call history"))
                .takeIf { it.isNotEmpty() }?.let { return it }
            c.contentResolver.query(
                android.provider.CallLog.Calls.CONTENT_URI, arrayOf(android.provider.CallLog.Calls.NUMBER, android.provider.CallLog.Calls.CACHED_NAME),
                null, null, android.provider.CallLog.Calls.DATE + " DESC"
            )?.use { cur ->
                var k = 0
                while (cur.moveToNext() && k++ < 30) if (cur.getString(1).isNullOrBlank() && !cur.getString(0).isNullOrBlank()) { number = cur.getString(0); break }
            }
            if (number.isBlank()) return t(c, "شمارهٔ ناشناسی در تماس‌های اخیر نیست؛ شماره را هم بگویید.", "No unknown number in recent calls — say the number too.")
        }
        val i = Intent(android.provider.ContactsContract.Intents.Insert.ACTION).setType(android.provider.ContactsContract.RawContacts.CONTENT_TYPE)
            .putExtra(android.provider.ContactsContract.Intents.Insert.PHONE, number)
        if (name.isNotBlank()) i.putExtra(android.provider.ContactsContract.Intents.Insert.NAME, name)
        if (!open(c, i)) return t(c, "برنامهٔ مخاطبین باز نشد.", "Couldn't open Contacts.")
        return t(c, "📇 فرم مخاطب ${if (name.isNotBlank()) "«$name» " else ""}با شمارهٔ $number باز شد؛ «ذخیره» را بزنید.",
            "📇 New contact ${if (name.isNotBlank()) "\"$name\" " else ""}with $number is ready — press Save.")
    }
}

class DexGeoReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != DexLife.ACTION_GEO) return
        val id = intent.getLongExtra("id", -1L).takeIf { it > 0 } ?: return
        if (!intent.hasExtra(LocationManager.KEY_PROXIMITY_ENTERING)) return
        DexLife.onGeo(context.applicationContext, id, intent.getBooleanExtra(LocationManager.KEY_PROXIMITY_ENTERING, false))
    }
}

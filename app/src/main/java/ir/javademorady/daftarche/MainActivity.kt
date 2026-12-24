package ir.javademorady.daftarche

import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.app.AlarmManager
import android.app.PendingIntent
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.*
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Typeface
import android.graphics.Color
import android.content.Intent
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.Calendar

private data class CalendarEvent(val month: Int, val day: Int, val title: String, val type: String)

private data class Note(
    val id: Long, val title: String, val body: String, val category: String,
    val tags: String, val createdAt: Long, val updatedAt: Long, val locked: Boolean, val reminderAt: Long?
)

private data class Thought(val id: Long, val title: String, val body: String, val category: String, val createdAt: Long, val updatedAt: Long, val locked: Boolean)

private class NotesDb(context: android.content.Context) :
    SQLiteOpenHelper(context, "daftarche.db", null, 4) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE notes(
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            title TEXT NOT NULL, body TEXT NOT NULL, category TEXT NOT NULL,
            tags TEXT NOT NULL, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, locked INTEGER NOT NULL DEFAULT 0, reminder_at INTEGER
        )""")
        createThoughtsTable(db)
    }
    private fun createThoughtsTable(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS thoughts(
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            title TEXT NOT NULL, body TEXT NOT NULL, category TEXT NOT NULL,
            created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, locked INTEGER NOT NULL DEFAULT 0
        )""")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            createThoughtsTable(db)
            db.execSQL("ALTER TABLE notes ADD COLUMN locked INTEGER NOT NULL DEFAULT 0")
        } else if (oldVersion < 3) {
            db.execSQL("ALTER TABLE notes ADD COLUMN locked INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE thoughts ADD COLUMN locked INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 4) db.execSQL("ALTER TABLE notes ADD COLUMN reminder_at INTEGER")
    }
    fun save(id: Long?, title: String, body: String, category: String, tags: String, reminderAt: Long?): Long {
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put("title", title); put("body", body); put("category", category)
            put("tags", tags); put("updated_at", now); if (reminderAt == null) putNull("reminder_at") else put("reminder_at", reminderAt)
            if (id == null) put("created_at", now)
        }
        return if (id == null) writableDatabase.insert("notes", null, values)
        else { writableDatabase.update("notes", values, "id=?", arrayOf(id.toString())); id }
    }
    fun delete(id: Long) { writableDatabase.delete("notes", "id=? AND locked=0", arrayOf(id.toString())) }
    fun setNoteLocked(id: Long, locked: Boolean) { writableDatabase.execSQL("UPDATE notes SET locked=? WHERE id=?", arrayOf(if (locked) 1 else 0, id)) }
    fun saveThought(id: Long?, title: String, body: String, category: String) {
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put("title", title); put("body", body); put("category", category)
            put("updated_at", now)
            if (id == null) put("created_at", now)
        }
        if (id == null) writableDatabase.insert("thoughts", null, values)
        else writableDatabase.update("thoughts", values, "id=?", arrayOf(id.toString()))
    }
    fun deleteThought(id: Long) { writableDatabase.delete("thoughts", "id=? AND locked=0", arrayOf(id.toString())) }
    fun setThoughtLocked(id: Long, locked: Boolean) { writableDatabase.execSQL("UPDATE thoughts SET locked=? WHERE id=?", arrayOf(if (locked) 1 else 0, id)) }

    fun exportBackup(): String {
        val root = JSONObject()
        root.put("format", "daftarche-backup")
        root.put("version", 1)
        val noteArray = JSONArray()
        readableDatabase.rawQuery("SELECT * FROM notes ORDER BY id", null).use { c ->
            while (c.moveToNext()) {
                noteArray.put(JSONObject().apply {
                    put("id", c.getLong(0)); put("title", c.getString(1)); put("body", c.getString(2))
                    put("category", c.getString(3)); put("tags", c.getString(4))
                    put("createdAt", c.getLong(5)); put("updatedAt", c.getLong(6)); put("locked", c.getInt(7) == 1); if (!c.isNull(8)) put("reminderAt", c.getLong(8))
                })
            }
        }
        val thoughtArray = JSONArray()
        readableDatabase.rawQuery("SELECT * FROM thoughts ORDER BY id", null).use { c ->
            while (c.moveToNext()) {
                thoughtArray.put(JSONObject().apply {
                    put("id", c.getLong(0)); put("title", c.getString(1)); put("body", c.getString(2))
                    put("category", c.getString(3)); put("createdAt", c.getLong(4))
                    put("updatedAt", c.getLong(5)); put("locked", c.getInt(6) == 1)
                })
            }
        }
        root.put("notes", noteArray)
        root.put("thoughts", thoughtArray)
        return root.toString(2)
    }

    fun restoreBackup(json: String) {
        val root = JSONObject(json)
        require(root.optString("format") == "daftarche-backup") { "فایل انتخاب‌شده پشتیبان دفترچه یادداشت نیست." }
        val noteArray = root.optJSONArray("notes") ?: JSONArray()
        val thoughtArray = root.optJSONArray("thoughts") ?: JSONArray()
        writableDatabase.beginTransaction()
        try {
            writableDatabase.delete("notes", null, null)
            writableDatabase.delete("thoughts", null, null)
            for (i in 0 until noteArray.length()) {
                val item = noteArray.getJSONObject(i)
                val values = ContentValues().apply {
                    put("id", item.getLong("id")); put("title", item.optString("title"))
                    put("body", item.optString("body")); put("category", item.optString("category", "شخصی"))
                    put("tags", item.optString("tags")); put("created_at", item.optLong("createdAt"))
                    put("updated_at", item.optLong("updatedAt")); put("locked", if (item.optBoolean("locked")) 1 else 0); if (item.has("reminderAt") && !item.isNull("reminderAt")) put("reminder_at", item.getLong("reminderAt"))
                }
                writableDatabase.insertOrThrow("notes", null, values)
            }
            for (i in 0 until thoughtArray.length()) {
                val item = thoughtArray.getJSONObject(i)
                val values = ContentValues().apply {
                    put("id", item.getLong("id")); put("title", item.optString("title"))
                    put("body", item.optString("body")); put("category", item.optString("category", "ایده"))
                    put("created_at", item.optLong("createdAt")); put("updated_at", item.optLong("updatedAt"))
                    put("locked", if (item.optBoolean("locked")) 1 else 0)
                }
                writableDatabase.insertOrThrow("thoughts", null, values)
            }
            writableDatabase.setTransactionSuccessful()
        } finally {
            writableDatabase.endTransaction()
        }
    }

    fun allThoughts(query: String = "", category: String = "همه"): List<Thought> {
        val out = mutableListOf<Thought>()
        val sql = StringBuilder("SELECT * FROM thoughts WHERE 1=1")
        val args = mutableListOf<String>()
        if (category != "همه") { sql.append(" AND category=?"); args.add(category) }
        if (query.isNotBlank()) {
            sql.append(" AND (title LIKE ? OR body LIKE ? OR category LIKE ?)")
            val q = "%${query.trim()}%"
            repeat(3) { args.add(q) }
        }
        sql.append(" ORDER BY updated_at DESC")
        readableDatabase.rawQuery(sql.toString(), args.toTypedArray()).use { c ->
            while (c.moveToNext()) out.add(Thought(c.getLong(0), c.getString(1), c.getString(2),
                c.getString(3), c.getLong(4), c.getLong(5), c.getInt(6) == 1))
        }
        return out
    }
    private fun normalizeSearchText(value: String): String {
        return value.lowercase()
            .replace('ي', 'ی').replace('ى', 'ی')
            .replace('ك', 'ک').replace('ۀ', 'ه').replace('ة', 'ه')
            .replace(Regex("[\\u064B-\\u065F\\u0670]"), "")
            .replace("ـ", "")
            .replace(Regex("[\\u200C\\u200F\\u202A-\\u202E]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun all(query: String = "", category: String = "همه", mode: String = "همه موارد",
             fromDate: Long? = null, toDateExclusive: Long? = null) : List<Note> {
        val out = mutableListOf<Note>()
        val sql = StringBuilder("SELECT * FROM notes WHERE 1=1")
        val args = mutableListOf<String>()
        if (category != "همه") { sql.append(" AND category=?"); args.add(category) }
        if (fromDate != null) { sql.append(" AND updated_at>=?"); args.add(fromDate.toString()) }
        if (toDateExclusive != null) { sql.append(" AND updated_at<?"); args.add(toDateExclusive.toString()) }
        sql.append(" ORDER BY updated_at DESC")
        readableDatabase.rawQuery(sql.toString(), args.toTypedArray()).use { c ->
            while (c.moveToNext()) out.add(Note(
                c.getLong(0), c.getString(1), c.getString(2), c.getString(3),
                c.getString(4), c.getLong(5), c.getLong(6), c.getInt(7) == 1, if (c.isNull(8)) null else c.getLong(8)
            ))
        }
        if (query.isBlank()) return out
        val fields: List<(Note) -> String> = when (mode) {
            "عنوان" -> listOf({ note -> note.title })
            "متن یادداشت" -> listOf({ note -> note.body })
            "دسته‌بندی" -> listOf({ note -> note.category })
            "برچسب" -> listOf({ note -> note.tags })
            else -> listOf({ note -> note.title }, { note -> note.body }, { note -> note.category }, { note -> note.tags })
        }
        val terms = query.split(Regex("\\s+")).map { normalizeSearchText(it) }.filter { it.isNotBlank() }
        return out.filter { note ->
            val searchable = fields.map { field -> normalizeSearchText(field(note)) }.joinToString(" ")
            terms.all { term -> searchable.contains(term) }
        }
    }
}

class MainActivity : android.app.Activity() {
    private lateinit var db: NotesDb
    private val CREATE_BACKUP_REQUEST = 701
    private val RESTORE_BACKUP_REQUEST = 702
    private var selectedReminderAt: Long? = null
    private lateinit var list: LinearLayout
    private lateinit var countLabel: TextView
    private lateinit var search: EditText
    private lateinit var category: Spinner
    private lateinit var searchMode: Spinner
    private lateinit var fromDateButton: Button
    private lateinit var toDateButton: Button
    private var fromDate: Long? = null
    private var toDateExclusive: Long? = null
    private var currentCategory = "همه"
    private var currentSearchMode = "همه موارد"
    private val categories = listOf("همه", "شخصی", "کاری", "آموزشی", "ایده‌ها", "روزانه", "خانواده", "متفرقه")
    private val searchModes = listOf("همه موارد", "عنوان", "متن یادداشت", "دسته‌بندی", "برچسب")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        db = NotesDb(this)
        createReminderChannel()
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 803)
        }
        window.statusBarColor = Color.rgb(32, 75, 92)
        window.navigationBarColor = Color.rgb(32, 75, 92)
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 18, 18, 12)
            setBackgroundColor(Color.rgb(246, 248, 249))
        }
        val header = TextView(this).apply {
            text = "دفترچه یادداشت"
            textSize = 25f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(24, 76, 91)); gravity = Gravity.CENTER
            setPadding(12, 16, 12, 8)
            background = roundedPanel(Color.rgb(224, 242, 240), 22)
        }
        val subtitle = TextView(this).apply {
            text = "یادداشت‌هایت را ثبت کن، مرتب کن و سریع پیدا کن"
            textSize = 13f; gravity = Gravity.CENTER
            setTextColor(Color.rgb(83, 101, 111)); setPadding(4, 0, 4, 10)
        }
        val todayLabel = TextView(this).apply {
            text = "امروز  •  " + persianDate(System.currentTimeMillis())
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(24, 91, 87))
            setPadding(12, 9, 12, 9)
            background = roundedPanel(Color.rgb(232, 246, 242), 18)
        }
        search = EditText(this).apply {
            hint = "جستجو در عنوان، متن، دسته‌بندی و برچسب‌ها"
            textSize = 15f
            setSingleLine(true)
            maxLines = 1
            isHorizontalScrollBarEnabled = false
            setTextColor(Color.rgb(20, 42, 52))
            setHintTextColor(Color.rgb(92, 111, 120))
            includeFontPadding = true
            gravity = Gravity.CENTER_VERTICAL or Gravity.RIGHT
            setPadding(16, 8, 16, 8)
            background = roundedPanel(Color.WHITE, 16, Color.rgb(80, 139, 148))
            minimumHeight = (54 * resources.displayMetrics.density).toInt()
            contentDescription = "جستجوی یادداشت‌ها"
        }
        category = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, categories)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: AdapterView<*>?) {}
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    currentCategory = categories[position]; refresh()
                }
            }
        }
        searchMode = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, searchModes)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: AdapterView<*>?) {}
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    currentSearchMode = searchModes[position]
                    refresh()
                }
            }
        }
        val dateFilters = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        fromDateButton = Button(this).apply {
            text = "از تاریخ"
            setOnClickListener { chooseDate(true) }
        }
        toDateButton = Button(this).apply {
            text = "تا تاریخ"
            setOnClickListener { chooseDate(false) }
        }
        val clearDates = Button(this).apply {
            text = "پاک‌کردن"
            setOnClickListener {
                fromDate = null; toDateExclusive = null
                fromDateButton.text = "از تاریخ"; toDateButton.text = "تا تاریخ"
                refresh()
            }
        }
        dateFilters.addView(fromDateButton, LinearLayout.LayoutParams(0, -2, 1f))
        dateFilters.addView(toDateButton, LinearLayout.LayoutParams(0, -2, 1f))
        dateFilters.addView(clearDates, LinearLayout.LayoutParams(0, -2, 1f))
        val events = Button(this).apply { text = "تقویم مناسبت‌های ملی و تاریخی"; setOnClickListener { showEventsCalendar() } }
        val searchEvents = Button(this).apply {
            text = "جستجو در مناسبت‌ها"
            setOnClickListener { showEventSearch() }
        }
        val thoughtsButton = Button(this).apply {
            text = "دفتر اندیشه‌ها"
            setOnClickListener { showThoughts() }
        }
        val backupButton = Button(this).apply {
            text = "پشتیبان‌گیری و بازیابی"
            setOnClickListener { showBackupOptions() }
        }
        val add = Button(this).apply {
            text = "＋ یادداشت تازه"
            textSize = 16f; setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(32, 105, 117))
            setOnClickListener { editNote(null) }
        }
        countLabel = TextView(this).apply {
            textSize = 13f; setTextColor(Color.GRAY); setPadding(4, 12, 4, 6)
            tag = "count"
        }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply { addView(list) }
        root.addView(header)
        root.addView(subtitle)
        root.addView(todayLabel, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 10 })
        listOf(fromDateButton, toDateButton, clearDates, events, searchEvents, thoughtsButton, backupButton).forEach {
            styleActionButton(it, false)
        }
        styleActionButton(add, true)
        root.addView(search, LinearLayout.LayoutParams(-1, (58 * resources.displayMetrics.density).toInt()).apply { bottomMargin = 6 })
        root.addView(category, LinearLayout.LayoutParams(-1, 48))
        root.addView(searchMode, LinearLayout.LayoutParams(-1, 44))
        root.addView(dateFilters, LinearLayout.LayoutParams(-1, 48))
        val topicsGrid = android.widget.GridLayout(this).apply {
            columnCount = 2
            rowCount = 2
            useDefaultMargins = false
            alignmentMode = android.widget.GridLayout.ALIGN_BOUNDS
            setPadding(0, 6, 0, 6)
        }
        val topicCards = listOf(events, searchEvents, thoughtsButton, backupButton)
        topicCards.forEachIndexed { index, button ->
            button.textSize = 13f
            button.maxLines = 2
            button.minHeight = (76 * resources.displayMetrics.density).toInt()
            button.setPadding(8, 8, 8, 8)
            val lp = android.widget.GridLayout.LayoutParams(
                android.widget.GridLayout.spec(index / 2, 1f),
                android.widget.GridLayout.spec(index % 2, 1f)
            ).apply {
                width = 0
                height = (78 * resources.displayMetrics.density).toInt()
                setMargins(5, 5, 5, 5)
            }
            topicsGrid.addView(button, lp)
        }
        root.addView(topicsGrid, LinearLayout.LayoutParams(-1, -2))
        root.addView(add, LinearLayout.LayoutParams(-1, 54))
        root.addView(countLabel)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { refresh() }
            override fun afterTextChanged(s: Editable?) {}
        })
        refresh()
    }


    private fun roundedPanel(fill: Int, radiusDp: Int, stroke: Int? = null): android.graphics.drawable.GradientDrawable {
        return android.graphics.drawable.GradientDrawable().apply {
            setColor(fill)
            cornerRadius = radiusDp * resources.displayMetrics.density
            if (stroke != null) setStroke((1 * resources.displayMetrics.density).toInt().coerceAtLeast(1), stroke)
        }
    }

    private fun styleActionButton(button: Button, primary: Boolean) {
        button.isAllCaps = false
        button.textSize = if (primary) 16f else 13f
        button.typeface = if (primary) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        button.setTextColor(if (primary) Color.WHITE else Color.rgb(34, 82, 94))
        button.background = roundedPanel(
            if (primary) Color.rgb(29, 112, 119) else Color.rgb(231, 241, 242),
            if (primary) 18 else 14,
            if (primary) null else Color.rgb(211, 227, 228)
        )
        button.elevation = 2f
        button.minHeight = if (primary) 52 else 46
    }

    private fun createReminderChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel("daftarche_reminders", "یادآوری یادداشت‌ها", NotificationManager.IMPORTANCE_DEFAULT)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }
    private fun reminderIntent(id: Long, title: String, body: String): PendingIntent {
        val intent = Intent(this, ReminderReceiver::class.java).apply { putExtra("note_id", id); putExtra("title", title); putExtra("body", body) }
        return PendingIntent.getBroadcast(this, id.toInt(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
    private fun scheduleReminder(id: Long, title: String, body: String, at: Long) {
        val alarm = getSystemService(ALARM_SERVICE) as AlarmManager
        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, reminderIntent(id, title, body))
        Toast.makeText(this, "یادآوری تنظیم شد.", Toast.LENGTH_SHORT).show()
    }
    private fun cancelReminder(id: Long) {
        val alarm = getSystemService(ALARM_SERVICE) as AlarmManager
        alarm.cancel(reminderIntent(id, "", ""))
    }

    private fun showBackupOptions() {
        AlertDialog.Builder(this)
            .setTitle("پشتیبان‌گیری و بازیابی")
            .setItems(arrayOf("ذخیره فایل پشتیبان", "بازیابی از فایل پشتیبان")) { _, which ->
                if (which == 0) {
                    val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "application/json"
                        putExtra(Intent.EXTRA_TITLE, "daftarche-backup.json")
                    }
                    startActivityForResult(intent, CREATE_BACKUP_REQUEST)
                } else {
                    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "application/json"
                    }
                    startActivityForResult(intent, RESTORE_BACKUP_REQUEST)
                }
            }.setNegativeButton("انصراف", null).show()
    }

    @Deprecated("Deprecated in Android API; retained for broad device compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri: Uri = data?.data ?: return
        try {
            if (requestCode == CREATE_BACKUP_REQUEST) {
                contentResolver.openOutputStream(uri)?.use { stream ->
                    OutputStreamWriter(stream, Charsets.UTF_8).use { writer ->
                        writer.write(db.exportBackup())
                    }
                } ?: throw IllegalStateException("امکان نوشتن فایل وجود ندارد.")
                Toast.makeText(this, "فایل پشتیبان ذخیره شد.", Toast.LENGTH_LONG).show()
            } else if (requestCode == RESTORE_BACKUP_REQUEST) {
                val json = contentResolver.openInputStream(uri)?.use { stream ->
                    BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).readText()
                } ?: throw IllegalStateException("امکان خواندن فایل وجود ندارد.")
                AlertDialog.Builder(this)
                    .setTitle("تأیید بازیابی")
                    .setMessage("با بازیابی، یادداشت‌ها و اندیشه‌های فعلی جایگزین محتوای فایل پشتیبان می‌شوند. پیش از ادامه، از اطلاعات فعلی نسخه پشتیبان بگیرید. ادامه می‌دهید؟")
                    .setNegativeButton("انصراف", null)
                    .setPositiveButton("بازیابی") { _, _ ->
                        try {
                            db.restoreBackup(json)
                            refresh()
                            Toast.makeText(this, "بازیابی با موفقیت انجام شد.", Toast.LENGTH_LONG).show()
                        } catch (e: Exception) {
                            Toast.makeText(this, "فایل پشتیبان معتبر نیست: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }.show()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "عملیات انجام نشد: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun showThoughts() {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(12, 8, 12, 8) }
        val query = EditText(this).apply { hint = "جستجو در عنوان، متن و دسته اندیشه"; setSingleLine(true) }
        val types = listOf("همه", "ایده", "پرسش", "تأمل", "هدف", "تصمیم", "الهام")
        val filter = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, types)
        }
        val add = Button(this).apply { text = "＋ ثبت اندیشه تازه" }
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply { addView(results) }
        panel.addView(query); panel.addView(filter); panel.addView(add)
        panel.addView(scroll, LinearLayout.LayoutParams(-1, 390))
        val dialog = AlertDialog.Builder(this).setTitle("دفتر اندیشه‌ها")
            .setView(panel).setPositiveButton("بستن", null).create()
        fun render() {
            results.removeAllViews()
            val thoughts = db.allThoughts(query.text.toString(), filter.selectedItem?.toString() ?: "همه")
            if (thoughts.isEmpty()) {
                results.addView(TextView(this).apply {
                    text = "هنوز اندیشه‌ای ثبت نشده است. می‌توانی ایده‌ها، پرسش‌ها و تصمیم‌هایت را اینجا نگه داری."
                    textSize = 14f; gravity = Gravity.CENTER; setPadding(12, 28, 12, 28)
                })
            }
            thoughts.forEach { thought ->
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(14, 12, 14, 12)
                    setBackgroundColor(Color.WHITE); elevation = 2f
                }
                card.addView(TextView(this).apply {
                    text = thought.title.ifBlank { "اندیشه بدون عنوان" }; textSize = 17f
                    typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.rgb(32,75,92))
                })
                card.addView(TextView(this).apply {
                    text = thought.body.take(180); textSize = 14f
                    setTextColor(Color.DKGRAY); setPadding(0,6,0,4)
                })
                card.addView(TextView(this).apply {
                    text = "${thought.category}  •  ${persianDate(thought.updatedAt)}"
                    textSize = 11f; setTextColor(Color.GRAY)
                })
                card.addView(TextView(this).apply {
                    text = if (thought.locked) "🔒 قفل‌شده" else "برای گزینه‌های بیشتر لمس طولانی کن"
                    textSize = 10f; setTextColor(Color.GRAY)
                })
                card.setOnClickListener {
                    if (thought.locked) showLockedThought(thought) else editThought(thought)
                    render()
                }
                card.setOnLongClickListener {
                    val options = if (thought.locked) arrayOf("بازکردن قفل", "مشاهده") else arrayOf("قفل‌کردن", "ویرایش", "حذف")
                    AlertDialog.Builder(this).setTitle("مدیریت اندیشه").setItems(options) { _, which ->
                        if (thought.locked) {
                            if (which == 0) db.setThoughtLocked(thought.id, false) else showLockedThought(thought)
                        } else when (which) {
                            0 -> db.setThoughtLocked(thought.id, true)
                            1 -> editThought(thought)
                            2 -> AlertDialog.Builder(this).setTitle("حذف اندیشه").setMessage("این نوشته حذف شود؟")
                                .setNegativeButton("انصراف", null)
                                .setPositiveButton("حذف") { _, _ -> db.deleteThought(thought.id); render() }.show()
                        }
                        render()
                    }.show()
                    true
                }
                results.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 9 })
            }
        }
        add.setOnClickListener { editThought(null); render() }
        query.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { render() }
            override fun afterTextChanged(s: Editable?) {}
        })
        filter.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) { render() }
        }
        render()
        dialog.show()
    }

    private fun showLockedNote(note: Note) {
        AlertDialog.Builder(this).setTitle("🔒 ${note.title.ifBlank { "یادداشت قفل‌شده" }}")
            .setMessage(note.body).setPositiveButton("بستن", null).show()
    }

    private fun showLockedThought(thought: Thought) {
        AlertDialog.Builder(this).setTitle("🔒 ${thought.title.ifBlank { "اندیشه قفل‌شده" }}")
            .setMessage(thought.body).setPositiveButton("بستن", null).show()
    }

    private fun editThought(thought: Thought?) {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(18, 8, 18, 4) }
        val title = EditText(this).apply { hint = "عنوان اندیشه"; setText(thought?.title ?: "") }
        val body = EditText(this).apply {
            hint = "اندیشه، ایده یا پرسش خود را بنویس…"; minLines = 6; gravity = Gravity.TOP
            setText(thought?.body ?: "")
        }
        val kinds = listOf("ایده", "پرسش", "تأمل", "هدف", "تصمیم", "الهام")
        val category = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, kinds)
            setSelection(kinds.indexOf(thought?.category ?: "ایده").coerceAtLeast(0))
        }
        panel.addView(title); panel.addView(category); panel.addView(body)
        AlertDialog.Builder(this).setTitle(if (thought == null) "اندیشه تازه" else "ویرایش اندیشه")
            .setView(ScrollView(this).apply { addView(panel) })
            .setNegativeButton("انصراف", null)
            .setPositiveButton("ذخیره") { _, _ ->
                val t = title.text.toString().trim()
                val b = body.text.toString().trim()
                if (t.isNotBlank() || b.isNotBlank()) {
                    db.saveThought(thought?.id, t, b, category.selectedItem.toString())
                } else Toast.makeText(this, "عنوان یا متن اندیشه را وارد کن", Toast.LENGTH_SHORT).show()
            }.show()
    }

    private fun showJalaliDatePicker(initialMillis: Long, onSelected: (Long) -> Unit) {
        val parts = persianDate(initialMillis).substringAfter("، ").split(" ")
        val day = parts.getOrNull(0)?.toIntOrNull() ?: 1
        val month = (jalaliMonths.indexOf(parts.getOrNull(1)) + 1).coerceIn(1, 12)
        val year = parts.getOrNull(2)?.toIntOrNull() ?: currentJalaliYear()
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            setPadding(12, 16, 12, 8)
        }
        fun picker(min: Int, max: Int, value: Int, labels: Array<String>? = null) =
            NumberPicker(this).apply {
                minValue = min; maxValue = max; this.value = value.coerceIn(min, max)
                displayedValues = labels; wrapSelectorWheel = true
                descendantFocusability = NumberPicker.FOCUS_BLOCK_DESCENDANTS
            }
        // Broad historical and future range; not limited to +/-10 years.
        val yearPicker = picker(1, 3000, year).apply { wrapSelectorWheel = false }
        val monthPicker = picker(1, 12, month, jalaliMonths.toTypedArray())
        val dayPicker = picker(1, 31, day)
        panel.addView(dayPicker, LinearLayout.LayoutParams(0, 190, 1f))
        panel.addView(monthPicker, LinearLayout.LayoutParams(0, 190, 1.5f))
        panel.addView(yearPicker, LinearLayout.LayoutParams(0, 190, 1f))
        fun updateDays() {
            val maxDay = when {
                monthPicker.value <= 6 -> 31
                monthPicker.value <= 11 -> 30
                findGregorianDate(yearPicker.value, 12, 30) != null -> 30
                else -> 29
            }
            dayPicker.maxValue = maxDay
            if (dayPicker.value > maxDay) dayPicker.value = maxDay
        }
        monthPicker.setOnValueChangedListener { _, _, _ -> updateDays() }
        yearPicker.setOnValueChangedListener { _, _, _ -> updateDays() }
        updateDays()
        AlertDialog.Builder(this).setTitle("انتخاب تاریخ شمسی").setView(panel)
            .setNegativeButton("لغو", null)
            .setPositiveButton("تأیید") { _, _ ->
                val result = findGregorianDate(yearPicker.value, monthPicker.value, dayPicker.value)
                if (result != null) onSelected(result)
                else Toast.makeText(this, "این تاریخ معتبر نیست.", Toast.LENGTH_SHORT).show()
            }.show()
    }

    private fun chooseDate(isStart: Boolean) {
        val now = Calendar.getInstance()
        val initial = (if (isStart) fromDate else toDateExclusive)?.let {
            Calendar.getInstance().apply { timeInMillis = it }
        } ?: now
        showJalaliDatePicker(initial.timeInMillis) { selectedDate ->
            val selected = Calendar.getInstance().apply {
                timeInMillis = selectedDate
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (!isStart) add(Calendar.DAY_OF_MONTH, 1)
            }.timeInMillis
            if (isStart) {
                fromDate = selected
                fromDateButton.text = "از: " + persianDate(selected)
            } else {
                toDateExclusive = selected
                val shown = Calendar.getInstance().apply { timeInMillis = selected; add(Calendar.DAY_OF_MONTH, -1) }.timeInMillis
                toDateButton.text = "تا: " + persianDate(shown)
            }
            refresh()
        }
    }

    private fun persianDate(time: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = time }
        val gy = cal.get(Calendar.YEAR)
        val gm = cal.get(Calendar.MONTH) + 1
        val gd = cal.get(Calendar.DAY_OF_MONTH)
        val gDays = intArrayOf(0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)
        var jy = if (gy > 1600) 979 else 0
        val baseYear = if (gy > 1600) gy - 1600 else gy - 621
        val gy2 = if (gm > 2) baseYear + 1 else baseYear
        var days = 365 * baseYear + (gy2 + 3) / 4 - (gy2 + 99) / 100 +
            (gy2 + 399) / 400 - 80 + gd + gDays[gm - 1]
        jy += 33 * (days / 12053).toInt()
        days %= 12053
        jy += 4 * (days / 1461).toInt()
        days %= 1461
        if (days > 365) {
            jy += ((days - 1) / 365).toInt()
            days = (days - 1) % 365
        }
        val jm: Int
        val jd: Int
        if (days < 186) {
            jm = 1 + (days / 31).toInt()
            jd = 1 + (days % 31).toInt()
        } else {
            jm = 7 + ((days - 186) / 30).toInt()
            jd = 1 + ((days - 186) % 30).toInt()
        }
        val months = arrayOf("فروردین","اردیبهشت","خرداد","تیر","مرداد","شهریور","مهر","آبان","آذر","دی","بهمن","اسفند")
        val weekdays = arrayOf("یکشنبه","دوشنبه","سه‌شنبه","چهارشنبه","پنجشنبه","جمعه","شنبه")
        val weekday = weekdays[cal.get(Calendar.DAY_OF_WEEK) - 1]
        return "$weekday، $jd ${months[jm - 1]} $jy"
    }



    private val jalaliMonths = listOf("فروردین","اردیبهشت","خرداد","تیر","مرداد","شهریور","مهر","آبان","آذر","دی","بهمن","اسفند")
    private val calendarEvents = listOf(
        CalendarEvent(1,1,"آغاز نوروز","ملی"),
        CalendarEvent(1,6,"روز لباس اقوام ایران","فرهنگی"),
        CalendarEvent(1,12,"روز جمهوری اسلامی ایران","ملی"),
        CalendarEvent(1,13,"روز طبیعت","ملی"),
        CalendarEvent(1,20,"روز ملی فناوری هسته‌ای","ملی"),
        CalendarEvent(2,1,"روز بزرگداشت سعدی، روز نثر فارسی و روز شهدای ورزشکار","ادبی و تاریخی"),
        CalendarEvent(2,10,"روز ملی خلیج فارس","ملی"),
        CalendarEvent(3,20,"روز جهانی صنایع دستی و روز ملی فرش","فرهنگی"),
        CalendarEvent(2,21,"روز بزرگداشت مختومقلی فراغی","ادبی و تاریخی"),
        CalendarEvent(2,25,"روز بزرگداشت فردوسی","ادبی و تاریخی"),
        CalendarEvent(2,27,"روز اقتدار دریایی ایران","ملی"),
        CalendarEvent(3,14,"رحلت امام خمینی (ره)","تاریخی"),
        CalendarEvent(3,15,"قیام ۱۵ خرداد","تاریخی"),
        CalendarEvent(3,23,"روز شهدای اقتدار و اتحاد ملی ایران","ملی و تاریخی"),
        CalendarEvent(4,14,"روز قلم","فرهنگی"),
        CalendarEvent(4,22,"روز میلاد خوارزمی و روز فناوری اطلاعات","علمی و فرهنگی"),
        CalendarEvent(5,28,"روز بزرگداشت ابوعلی سینا و روز پزشک","ملی و تاریخی"),
        CalendarEvent(6,1,"روز پرچم","ملی"),
        CalendarEvent(6,2,"روز بزرگداشت شهدای منا","تاریخی"),
        CalendarEvent(6,4,"روز سرباز","ملی"),
        CalendarEvent(6,27,"روز شعر و ادب فارسی","فرهنگی"),
        CalendarEvent(7,1,"آغاز هفته دفاع مقدس","تاریخی"),
        CalendarEvent(7,2,"روز لباس اقوام ایران (نوروز بزرگ)","فرهنگی"),
        CalendarEvent(7,20,"روز بزرگداشت حافظ و روز ملی مدیریت بحران و بلایای طبیعی","ادبی و ملی"),
        CalendarEvent(8,1,"روز بزرگداشت ابوالفضل بیهقی","ادبی و تاریخی"),
        CalendarEvent(8,13,"روز دانش‌آموز","ملی و تاریخی"),
        CalendarEvent(8,18,"روز بزرگداشت علامه اقبال لاهوری","ادبی و تاریخی"),
        CalendarEvent(8,24,"روز کتاب و کتاب‌خوانی","فرهنگی"),
        CalendarEvent(8,27,"روز ملی چوگان","فرهنگی و تاریخی"),
        CalendarEvent(8,30,"روز حکمت و فلسفه و بزرگداشت ابونصر فارابی","علمی و فرهنگی"),
        CalendarEvent(9,9,"روز ترویج زکات","فرهنگی"),
        CalendarEvent(9,11,"سالروز شهادت میرزا کوچک‌خان جنگلی","تاریخی"),
        CalendarEvent(10,4,"روز بزرگداشت رودکی","ادبی و تاریخی"),
        CalendarEvent(10,16,"روز شهدای دانشجو","تاریخی"),
        CalendarEvent(11,6,"روز آواها و نواهای ایرانی","فرهنگی"),
        CalendarEvent(11,9,"روز اطلاعات و عملیات دفاع مقدس","تاریخی"),
        CalendarEvent(11,16,"روز نهضت نرم‌افزاری و آزاداندیشی","علمی و فرهنگی"),
        CalendarEvent(11,30,"روز گفت‌وگوی بین‌ادیان","فرهنگی و اجتماعی"),
        CalendarEvent(12,8,"روز حمایت از بیماران نادر","سلامت"),
        CalendarEvent(9,16,"روز دانشجو","ملی و تاریخی"),
        CalendarEvent(12,5,"روز مهندس","ملی"),
        CalendarEvent(12,15,"روز درختکاری","ملی"),
        CalendarEvent(12,29,"روز ملی شدن صنعت نفت ایران","ملی و تاریخی")
    )

    // Lunar occasions are calculated for each Jalali year instead of being
    // stored on a fixed Solar Hijri date.
    private fun calendarEventsForJalaliYear(year: Int): List<CalendarEvent> {
        val events = calendarEvents.toMutableList()
        val scan = Calendar.getInstance().apply {
            set(year + 621, Calendar.MARCH, 1, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        repeat(410) {
            val lunar = android.icu.util.IslamicCalendar(
                android.icu.util.TimeZone.getDefault(),
                android.icu.util.ULocale("en@calendar=islamic-umalqura")
            ).apply {
                timeInMillis = scan.timeInMillis - 24L * 60L * 60L * 1000L
            }
            val lunarMonth = lunar.get(android.icu.util.Calendar.MONTH)
            val lunarDay = lunar.get(android.icu.util.Calendar.DAY_OF_MONTH)
            val occasionTitle = when {
                lunarMonth == 6 && lunarDay == 1 -> "روز نهج‌البلاغه (اول رجب)"
                lunarMonth == 6 && lunarDay == 10 -> "روز پسر؛ سالروز میلاد امام محمدتقی جوادالائمه علیه‌السلام"
                lunarMonth == 6 && lunarDay == 13 -> "ولادت باسعادت حضرت علی علیه‌السلام (۱۳ رجب)"
                lunarMonth == 8 && lunarDay == 1 -> "روز قرآن؛ آغاز ماه نزول قرآن"
                else -> null
            }
            if (occasionTitle != null) {
                val parts = persianDate(scan.timeInMillis)
                    .substringAfter("، ").trim().split(Regex("\\s+"))
                val day = parts.getOrNull(0)?.toIntOrNull()
                val month = jalaliMonths.indexOf(parts.getOrNull(1)) + 1
                if (day != null && month in 1..12) {
                    events.add(CalendarEvent(month, day, occasionTitle, "مذهبی و فرهنگی"))
                }
            }
            scan.add(Calendar.DAY_OF_MONTH, 1)
        }
        return events
    }

    private fun findGregorianDate(jy: Int, jm: Int, jd: Int): Long? {
    if (jm !in 1..12 || jd !in 1..31) return null
    val scan = Calendar.getInstance().apply {
        // A Jalali year starts around March 20/21; scan from March 1
        // through early April of the following Gregorian year.
        set(jy + 621, Calendar.MARCH, 1, 12, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }
    repeat(410) {
        val parts = persianDate(scan.timeInMillis)
            .substringAfter("، ").trim().split(Regex("\\s+"))
        if (parts.size >= 3) {
            val day = parts[0].toIntOrNull()
            val month = jalaliMonths.indexOf(parts[1]) + 1
            val year = parts[2].toIntOrNull()
            if (day == jd && month == jm && year == jy) return scan.timeInMillis
        }
        scan.add(Calendar.DAY_OF_MONTH, 1)
    }
    return null
}
    private fun showEventSearch() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 8, 16, 8)
        }
        val query = EditText(this).apply {
            hint = "جستجو در نام، دسته، روز و ماه مناسبت"
            textSize = 16f; setSingleLine(true)
            setTextColor(Color.rgb(25, 45, 54)); setHintTextColor(Color.rgb(105, 120, 128))
            gravity = Gravity.CENTER_VERTICAL or Gravity.RIGHT
            setPadding(16, 12, 16, 12)
            background = roundedPanel(Color.WHITE, 14, Color.rgb(155, 180, 185))
        }
        val types = listOf("همه دسته‌ها") + calendarEventsForJalaliYear(currentJalaliYear()).map { it.type }.distinct()
        val filter = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, types)
        }
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val resultScroll = ScrollView(this).apply { addView(results) }
        panel.addView(query)
        panel.addView(filter)
        panel.addView(resultScroll, LinearLayout.LayoutParams(-1, 420))
        val dialog = AlertDialog.Builder(this)
            .setTitle("جستجوی مناسبت‌ها")
            .setView(panel)
            .setPositiveButton("بستن", null)
            .create()
        fun render() {
            results.removeAllViews()
            val q = query.text.toString().trim()
                .replace('ي','ی').replace('ك','ک')
            val selectedType = filter.selectedItem?.toString() ?: "همه دسته‌ها"
            val year = currentJalaliYear()
            val matches = calendarEventsForJalaliYear(year).filter { event ->
                val title = event.title.replace('ي','ی').replace('ك','ک')
                val monthName = jalaliMonths[event.month - 1]
                val searchable = "${event.title} ${event.type} ${event.day} $monthName $year"
                    .replace('ي','ی').replace('ك','ک')
                (q.isBlank() || searchable.contains(q, ignoreCase = true)) &&
                    (selectedType == "همه دسته‌ها" || event.type == selectedType)
            }
            if (matches.isEmpty()) {
                results.addView(TextView(this).apply {
                    text = "مناسبتی با این عبارت پیدا نشد."
                    gravity = Gravity.CENTER
                    setPadding(12, 24, 12, 24)
                })
                return
            }
            matches.forEach { event ->
                val date = findGregorianDate(
                    currentJalaliYear(), event.month, event.day
                )
                val dateText = if (date != null) persianDate(date)
                    else "${event.day} ${jalaliMonths[event.month - 1]} ${currentJalaliYear()}"
                val item = TextView(this).apply {
                    text = "★ ${event.title}\n$dateText  •  ${event.type}"
                    textSize = 15f
                    setTextColor(Color.rgb(32,75,92))
                    highlightSearch(this, event.title, q)
                    setPadding(12, 14, 12, 14)
                    setBackgroundColor(Color.WHITE)
                    setOnClickListener {
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle(event.title)
                            .setMessage("$dateText\nدسته: ${event.type}")
                            .setPositiveButton("بستن", null)
                            .show()
                    }
                }
                val params = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 8 }
                results.addView(item, params)
            }
        }
        query.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { render() }
            override fun afterTextChanged(s: Editable?) {}
        })
        filter.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) { render() }
        }
        render()
        dialog.show()
    }

    private fun currentJalaliYear(): Int {
        val parts = persianDate(System.currentTimeMillis()).substringAfter("، ").split(" ")
        return parts.getOrNull(2)?.toIntOrNull() ?: 1405
    }

    private val hijriMonths = listOf("محرم","صفر","ربیع‌الاول","ربیع‌الثانی","جمادی‌الاول","جمادی‌الثانی","رجب","شعبان","رمضان","شوال","ذیقعده","ذیحجه")
    private val gregorianMonths = listOf("ژانویه","فوریه","مارس","آوریل","مه","ژوئن","ژوئیه","اوت","سپتامبر","اکتبر","نوامبر","دسامبر")

    private fun hijriDate(year: Int, month: Int, day: Int = 1): android.icu.util.IslamicCalendar =
        android.icu.util.IslamicCalendar(android.icu.util.TimeZone.getDefault(),
            android.icu.util.ULocale("en@calendar=islamic-umalqura")).apply {
            clear()
            set(android.icu.util.Calendar.YEAR, year)
            set(android.icu.util.Calendar.MONTH, month - 1)
            set(android.icu.util.Calendar.DAY_OF_MONTH, day)
            set(android.icu.util.Calendar.HOUR_OF_DAY, 12)
            // The Umm al-Qura date was appearing one day ahead in this app.
            // Apply the one-day correction consistently to displayed lunar dates.
            add(android.icu.util.Calendar.DAY_OF_MONTH, -1)
        }

    private fun eventsForCalendar(kind: String, year: Int): List<CalendarEvent> = when (kind) {
        "شمسی" -> calendarEventsForJalaliYear(year)
        "قمری" -> listOf(
            CalendarEvent(1,1,"آغاز سال قمری","مناسبت اسلامی"),
            CalendarEvent(1,10,"عاشورای حسینی","مذهبی"),
            CalendarEvent(2,20,"اربعین حسینی","مذهبی"),
            CalendarEvent(3,17,"میلاد پیامبر اکرم صلی‌الله‌علیه‌وآله و امام جعفر صادق علیه‌السلام","مذهبی"),
            CalendarEvent(6,3,"شهادت حضرت فاطمه زهرا سلام‌الله‌علیها (روایت مشهور)","مذهبی"),
            CalendarEvent(6,20,"ولادت حضرت فاطمه زهرا سلام‌الله‌علیها","مذهبی"),
            CalendarEvent(7,13,"ولادت امیرالمؤمنین امام علی علیه‌السلام","مذهبی"),
            CalendarEvent(7,27,"مبعث پیامبر اکرم صلی‌الله‌علیه‌وآله","مذهبی"),
            CalendarEvent(8,15,"ولادت امام مهدی عجل‌الله‌تعالی‌فرجه","مذهبی"),
            CalendarEvent(9,1,"آغاز ماه مبارک رمضان","مذهبی"),
            CalendarEvent(9,21,"شهادت امیرالمؤمنین امام علی علیه‌السلام","مذهبی"),
            CalendarEvent(10,1,"عید سعید فطر","مذهبی"),
            CalendarEvent(12,10,"عید سعید قربان","مذهبی"),
            CalendarEvent(12,18,"عید سعید غدیر خم","مذهبی")
        )
        else -> listOf(
            CalendarEvent(1,1,"آغاز سال نو میلادی","بین‌المللی"),
            CalendarEvent(1,4,"روز جهانی خط بریل","بین‌المللی"),
            CalendarEvent(1,24,"روز جهانی آموزش","بین‌المللی"),
            CalendarEvent(1,26,"روز جهانی انرژی پاک","محیط زیست"),
        CalendarEvent(1,27,"روز جهانی یادبود قربانیان هولوکاست","بین‌المللی"),
            CalendarEvent(2,2,"روز جهانی تالاب‌ها","محیط زیست"),
        CalendarEvent(2,4,"روز جهانی برادری انسانی","بین‌المللی"),
        CalendarEvent(2,6,"روز جهانی عدم‌مدارا با ناقص‌سازی اندام جنسی زنان","حقوق بشر"),
            CalendarEvent(2,11,"روز جهانی زنان و دختران در علم","علمی و فرهنگی"),
            CalendarEvent(2,13,"روز جهانی رادیو","بین‌المللی"),
            CalendarEvent(2,21,"روز جهانی زبان مادری","فرهنگی"),
            CalendarEvent(3,3,"روز جهانی حیات وحش","محیط زیست"),
            CalendarEvent(3,8,"روز جهانی زنان","بین‌المللی"),
            CalendarEvent(3,21,"روز جهانی نوروز و روز جهانی جنگل‌ها","فرهنگی و محیط زیست"),
            CalendarEvent(3,22,"روز جهانی آب","محیط زیست"),
            CalendarEvent(3,23,"روز جهانی هواشناسی","علمی"),
            CalendarEvent(4,7,"روز جهانی بهداشت","سلامت"),
            CalendarEvent(4,22,"روز زمین","محیط زیست"),
            CalendarEvent(5,1,"روز جهانی کارگر","بین‌المللی"),
            CalendarEvent(5,3,"روز جهانی آزادی مطبوعات","فرهنگی"),
            CalendarEvent(5,15,"روز جهانی خانواده","فرهنگی"),
            CalendarEvent(5,22,"روز جهانی تنوع زیستی","محیط زیست"),
            CalendarEvent(6,5,"روز جهانی محیط زیست","محیط زیست"),
            CalendarEvent(6,8,"روز جهانی اقیانوس‌ها","محیط زیست"),
            CalendarEvent(6,20,"روز جهانی پناهندگان","بین‌المللی"),
            CalendarEvent(7,11,"روز جهانی جمعیت","بین‌المللی"),
            CalendarEvent(7,18,"روز جهانی نلسون ماندلا","بین‌المللی"),
            CalendarEvent(7,30,"روز جهانی دوستی","فرهنگی"),
            CalendarEvent(8,12,"روز جهانی جوانان","فرهنگی"),
            CalendarEvent(9,8,"روز جهانی سوادآموزی","فرهنگی"),
            CalendarEvent(9,21,"روز جهانی صلح","بین‌المللی"),
            CalendarEvent(10,5,"روز جهانی معلم","فرهنگی"),
            CalendarEvent(10,10,"روز جهانی سلامت روان","سلامت"),
            CalendarEvent(10,16,"روز جهانی غذا","محیط زیست و سلامت"),
            CalendarEvent(10,24,"روز ملل متحد","بین‌المللی"),
            CalendarEvent(11,20,"روز جهانی کودک","فرهنگی"),
            CalendarEvent(12,1,"روز جهانی ایدز","سلامت"),
            CalendarEvent(12,3,"روز جهانی افراد دارای معلولیت","فرهنگی"),
            CalendarEvent(12,5,"روز جهانی داوطلبان","بین‌المللی"),
            CalendarEvent(12,10,"روز جهانی حقوق بشر","بین‌المللی"),
            CalendarEvent(12,18,"روز جهانی زبان عربی و روز جهانی مهاجران","فرهنگی"),
            CalendarEvent(12,25,"کریسمس","مناسبت فرهنگی")
        )
    }

    private fun showEventsCalendar() {
        val now = System.currentTimeMillis()
        val gToday = Calendar.getInstance().apply { timeInMillis = now }
        val jParts = persianDate(now).substringAfter("، ").split(" ")
        val jYear = jParts.getOrNull(2)?.toIntOrNull() ?: 1405
        val jMonth = (jalaliMonths.indexOf(jParts.getOrNull(1)) + 1).coerceIn(1,12)
        val jDay = jParts.getOrNull(0)?.toIntOrNull() ?: -1
        val hToday = android.icu.util.IslamicCalendar(android.icu.util.TimeZone.getDefault(),
            android.icu.util.ULocale("en@calendar=islamic-umalqura")).apply {
            timeInMillis = now - 24L * 60L * 60L * 1000L
        }

        var kind = "شمسی"
        var year = jYear
        var month = jMonth
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(10,8,10,8) }
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val prev = Button(this).apply { text = "ماه قبل" }
        val chooseYear = Button(this).apply { text = "انتخاب سال" }
        val next = Button(this).apply { text = "ماه بعد" }
        nav.addView(prev,LinearLayout.LayoutParams(0,-2,1f))
        nav.addView(chooseYear,LinearLayout.LayoutParams(0,-2,1.2f))
        nav.addView(next,LinearLayout.LayoutParams(0,-2,1f))
        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panel.addView(tabs); panel.addView(nav)
        panel.addView(TextView(this).apply {
            text = "★ روزهای دارای مناسبت؛ برای دیدن جزئیات، روز را انتخاب کن."
            textSize = 12f; setPadding(4,8,4,8)
        })
        panel.addView(rows)
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(panel) }
        val dialog = AlertDialog.Builder(this).setTitle("تقویم و مناسبت‌ها").setView(scroll)
            .setPositiveButton("بستن",null).create()
        val tabMap = linkedMapOf<String,Button>()

        fun names() = when(kind) { "قمری" -> hijriMonths; "میلادی" -> gregorianMonths; else -> jalaliMonths }
        fun firstMillis(): Long? = when(kind) {
            "قمری" -> hijriDate(year,month).timeInMillis
            "میلادی" -> Calendar.getInstance().apply { clear(); set(year,month-1,1,12,0,0) }.timeInMillis
            else -> findGregorianDate(year,month,1)
        }
        fun countDays() = when(kind) {
            "قمری" -> hijriDate(year,month).getActualMaximum(android.icu.util.Calendar.DAY_OF_MONTH)
            "میلادی" -> Calendar.getInstance().apply { clear(); set(year,month-1,1,12,0,0) }.getActualMaximum(Calendar.DAY_OF_MONTH)
            else -> if(month<=6) 31 else if(month<=11) 30 else if(findGregorianDate(year,12,30)!=null) 30 else 29
        }
        fun dateMillis(day:Int): Long? = when(kind) {
            "قمری" -> hijriDate(year,month,day).timeInMillis
            "میلادی" -> Calendar.getInstance().apply { clear(); set(year,month-1,day,12,0,0) }.timeInMillis
            else -> findGregorianDate(year,month,day)
        }
        fun label(day:Int) = day.toString()+" "+names()[month-1]+" "+year+
            if(kind=="قمری") " قمری" else ""
        fun today(day:Int) = when(kind) {
            "قمری" -> year==hToday.get(android.icu.util.Calendar.YEAR) && month==hToday.get(android.icu.util.Calendar.MONTH)+1 && day==hToday.get(android.icu.util.Calendar.DAY_OF_MONTH)
            "میلادی" -> year==gToday.get(Calendar.YEAR) && month==gToday.get(Calendar.MONTH)+1 && day==gToday.get(Calendar.DAY_OF_MONTH)
            else -> year==jYear && month==jMonth && day==jDay
        }
        fun cell(text:String,bg:Int,fg:Int,height:Int=48) = TextView(this).apply {
            this.text=text; gravity=Gravity.CENTER; textSize=14f; typeface=Typeface.DEFAULT_BOLD
            setTextColor(fg); background=roundedPanel(bg,9); setPadding(1,4,1,4)
            layoutParams=LinearLayout.LayoutParams(0,(height*resources.displayMetrics.density).toInt(),1f).apply { setMargins(2,2,2,2) }
        }
        fun render() {
            rows.removeAllViews()
            tabMap.forEach { (k,b) ->
                b.setTextColor(if(k==kind) Color.WHITE else Color.rgb(32,75,92))
                b.setBackgroundColor(if(k==kind) Color.rgb(32,105,117) else Color.LTGRAY)
            }
            chooseYear.text="انتخاب سال: "+year
            rows.addView(TextView(this).apply {
                text=names()[month-1]+" "+year; gravity=Gravity.CENTER; textSize=18f
                typeface=Typeface.DEFAULT_BOLD; setTextColor(Color.rgb(32,75,92)); setPadding(4,8,4,8)
            })
            val week=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
            listOf("ش","ی","د","س","چ","پ","ج").forEach { week.addView(cell(it,Color.rgb(32,75,92),Color.WHITE,40)) }
            rows.addView(week)
            val first=firstMillis() ?: return
            val offset=Calendar.getInstance().apply { timeInMillis=first }.get(Calendar.DAY_OF_WEEK)%7
            val events=eventsForCalendar(kind,year)
            for(w in 0 until 6) {
                val line=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
                for(c in 0 until 7) {
                    val d=w*7+c-offset+1
                    if(d !in 1..countDays()) line.addView(cell("",Color.WHITE,Color.DKGRAY))
                    else {
                        val dayEvents=events.filter { it.month==month && it.day==d }
                        val isToday=today(d)
                        val v=cell(d.toString()+(if(dayEvents.isEmpty()) "" else " ★"),
                            if(isToday) Color.rgb(32,105,117) else if(dayEvents.isEmpty()) Color.WHITE else Color.rgb(255,239,214),
                            if(isToday) Color.WHITE else if(dayEvents.isEmpty()) Color.rgb(55,70,78) else Color.rgb(170,75,25))
                        v.setOnClickListener {
                            val detail=if(dayEvents.isEmpty()) "برای این روز مناسبتی در فهرست ثبت نشده است."
                                else dayEvents.joinToString("\n") { "• "+it.title+" ("+it.type+")" }
                            val solar=dateMillis(d)?.let { "\nتاریخ شمسی: "+persianDate(it) } ?: ""
                            AlertDialog.Builder(this@MainActivity).setTitle(label(d)).setMessage(detail+solar)
                                .setPositiveButton("بستن",null).show()
                        }
                        line.addView(v)
                    }
                }
                rows.addView(line)
            }
        }
        listOf("شمسی","قمری","میلادی").forEach { k ->
            val b=Button(this).apply { text=k; setOnClickListener {
                kind=k
                when(k) {
                    "قمری" -> { year=hToday.get(android.icu.util.Calendar.YEAR); month=hToday.get(android.icu.util.Calendar.MONTH)+1 }
                    "میلادی" -> { year=gToday.get(Calendar.YEAR); month=gToday.get(Calendar.MONTH)+1 }
                    else -> { year=jYear; month=jMonth }
                }
                render()
            } }
            tabMap[k]=b; tabs.addView(b,LinearLayout.LayoutParams(0,-2,1f))
        }
        prev.setOnClickListener { if(month==1){month=12;year--}else month--;render() }
        next.setOnClickListener { if(month==12){month=1;year++}else month++;render() }
        chooseYear.setOnClickListener {
            val picker=NumberPicker(this).apply { minValue=1;maxValue=3000;value=year.coerceIn(1,3000);wrapSelectorWheel=false }
            AlertDialog.Builder(this).setTitle("انتخاب سال "+kind).setView(picker)
                .setNegativeButton("انصراف",null).setPositiveButton("تأیید"){_,_->year=picker.value;render()}.show()
        }
        render()
        dialog.show()
        dialog.window?.setLayout(android.view.WindowManager.LayoutParams.MATCH_PARENT,android.view.WindowManager.LayoutParams.MATCH_PARENT)
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.WHITE))
    }

    private fun highlightSearch(view: TextView, source: String, query: String) {
        if (query.isBlank()) return
        val normalizedSource = source.replace('ي', 'ی').replace('ك', 'ک')
        val normalizedQuery = query.trim().replace('ي', 'ی').replace('ك', 'ک')
        val index = normalizedSource.indexOf(normalizedQuery, ignoreCase = true)
        if (index >= 0 && index + normalizedQuery.length <= source.length) {
            val styled = android.text.SpannableString(source)
            styled.setSpan(android.text.style.BackgroundColorSpan(Color.rgb(255, 231, 153)),
                index, index + normalizedQuery.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            styled.setSpan(android.text.style.ForegroundColorSpan(Color.rgb(75, 55, 0)),
                index, index + normalizedQuery.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            view.text = styled
        }
    }

    private fun refresh() {
        if (!::list.isInitialized) return
        list.removeAllViews()
        val notes = db.all(search.text?.toString() ?: "", currentCategory, currentSearchMode, fromDate, toDateExclusive)
        countLabel.text = "${notes.size} یادداشت"
        if (notes.isEmpty()) {
            val empty = TextView(this).apply {
                text = if (search.text.isNullOrBlank()) "هنوز یادداشتی ثبت نشده است.\nاولین یادداشتت را بساز." else "نتیجه‌ای برای این جستجو پیدا نشد."
                gravity = Gravity.CENTER; textSize = 16f; setTextColor(Color.GRAY)
                setPadding(20, 50, 20, 50)
            }
            list.addView(empty); return
        }
        notes.forEach { note ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(16, 12, 16, 12)
                setBackgroundColor(Color.WHITE)
                val params = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 10 }
                layoutParams = params
                elevation = 2f
            }
            val title = TextView(this).apply {
                text = note.title.ifBlank { "بدون عنوان" }
                highlightSearch(this, text.toString(), search.text?.toString() ?: "")
                textSize = 18f; typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.rgb(32, 75, 92))
            }
            val preview = TextView(this).apply {
                text = note.body.replace("\n", " ").take(150)
                textSize = 14f; setTextColor(Color.DKGRAY); setPadding(0, 7, 0, 5)
            }
            val meta = TextView(this).apply {
                text = "${note.category}  •  ${persianDate(note.updatedAt)}" +
                    if (note.tags.isBlank()) "" else "  •  ${note.tags}"
                textSize = 11f; setTextColor(Color.GRAY)
            }
            card.addView(title); card.addView(preview); card.addView(meta)
            if (note.reminderAt != null) card.addView(TextView(this).apply {
                text = "⏰ یادآوری: " + persianDate(note.reminderAt)
                textSize = 11f; setTextColor(Color.rgb(160, 85, 20))
            })
            card.addView(TextView(this).apply {
                text = if (note.locked) "🔒 قفل‌شده" else "برای گزینه‌های بیشتر لمس طولانی کن"
                textSize = 10f; setTextColor(Color.GRAY)
            })
            card.setOnClickListener { if (note.locked) showLockedNote(note) else editNote(note) }
            card.setOnLongClickListener {
                val options = if (note.locked) arrayOf("بازکردن قفل", "مشاهده") else arrayOf("قفل‌کردن", "ویرایش", "حذف")
                AlertDialog.Builder(this).setTitle("مدیریت یادداشت").setItems(options) { _, which ->
                    if (note.locked) {
                        if (which == 0) db.setNoteLocked(note.id, false) else showLockedNote(note)
                    } else when (which) {
                        0 -> db.setNoteLocked(note.id, true)
                        1 -> editNote(note)
                        2 -> AlertDialog.Builder(this).setTitle("حذف یادداشت").setMessage("این یادداشت حذف شود؟")
                            .setNegativeButton("انصراف", null)
                            .setPositiveButton("حذف") { _, _ -> db.delete(note.id); refresh() }.show()
                    }
                    refresh()
                }.show()
                true
            }
            list.addView(card)
        }
    }

    private fun editNote(note: Note?) {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(20, 8, 20, 4)
        }
        val title = EditText(this).apply { hint = "عنوان یادداشت"; setText(note?.title ?: "") }
        val body = EditText(this).apply {
            hint = "متن یادداشت…"; minLines = 6; gravity = Gravity.TOP
            setText(note?.body ?: "")
        }
        val cat = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, categories.drop(1))
            val idx = categories.drop(1).indexOf(note?.category ?: "شخصی")
            setSelection(idx.coerceAtLeast(0))
        }
        val tags = EditText(this).apply { hint = "برچسب‌ها (با ویرگول جدا کن)"; setText(note?.tags ?: "") }
        selectedReminderAt = note?.reminderAt
        lateinit var reminderButton: Button
        reminderButton = Button(this).apply {
            text = if (selectedReminderAt == null) "تنظیم یادآوری" else "تغییر زمان یادآوری"
            setOnClickListener {
                val initial = Calendar.getInstance().apply { if (selectedReminderAt != null) timeInMillis = selectedReminderAt!! }
                showJalaliDatePicker(initial.timeInMillis) { selectedDate ->
                    TimePickerDialog(this@MainActivity, { _, hour, minute ->
                        val chosen = Calendar.getInstance().apply { timeInMillis = selectedDate; set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
                        if (chosen.timeInMillis <= System.currentTimeMillis()) Toast.makeText(this@MainActivity, "زمان باید در آینده باشد.", Toast.LENGTH_SHORT).show()
                        else { selectedReminderAt = chosen.timeInMillis; reminderButton.text = "یادآوری: " + persianDate(chosen.timeInMillis) }
                    }, initial.get(Calendar.HOUR_OF_DAY), initial.get(Calendar.MINUTE), true).show()
                }
            }
        }
        val clearReminder = Button(this).apply { text = "حذف یادآوری"; setOnClickListener { selectedReminderAt = null; reminderButton.text = "تنظیم یادآوری" } }
        panel.addView(title); panel.addView(body); panel.addView(cat); panel.addView(tags)
        panel.addView(reminderButton); panel.addView(clearReminder)
        val scroll = ScrollView(this).apply { addView(panel) }
        AlertDialog.Builder(this)
            .setTitle(if (note == null) "یادداشت تازه" else "ویرایش یادداشت")
            .setView(scroll)
            .setNegativeButton("انصراف", null)
            .setPositiveButton("ذخیره") { _, _ ->
                val t = title.text.toString().trim()
                val b = body.text.toString().trim()
                if (t.isNotBlank() || b.isNotBlank()) {
                    val savedId = db.save(note?.id, t, b, cat.selectedItem.toString(), tags.text.toString().trim(), selectedReminderAt)
                    if (selectedReminderAt != null) scheduleReminder(savedId, t.ifBlank { "یادآوری دفترچه یادداشت" }, b, selectedReminderAt!!)
                    else cancelReminder(savedId)
                    refresh()
                } else Toast.makeText(this, "عنوان یا متن یادداشت را وارد کن", Toast.LENGTH_SHORT).show()
            }.show()
    }

    override fun onDestroy() { db.close(); super.onDestroy() }
}

class ReminderReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: android.content.Context, intent: Intent) {
        val title = intent.getStringExtra("title") ?: "یادآوری دفترچه یادداشت"
        val body = intent.getStringExtra("body").orEmpty()
        val manager = context.getSystemService(android.content.Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26 && manager.getNotificationChannel("daftarche_reminders") == null) manager.createNotificationChannel(NotificationChannel("daftarche_reminders", "یادآوری یادداشت‌ها", NotificationManager.IMPORTANCE_DEFAULT))
        val builder = if (Build.VERSION.SDK_INT >= 26) android.app.Notification.Builder(context, "daftarche_reminders") else android.app.Notification.Builder(context)
        val notification = builder.setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(title).setContentText(body.take(180)).setAutoCancel(true).build()
        try { manager.notify(intent.getLongExtra("note_id", 0L).toInt(), notification) } catch (_: SecurityException) { }
    }
}

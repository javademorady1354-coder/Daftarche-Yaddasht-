package ir.javademorady.daftarche

import android.app.AlertDialog
import android.app.DatePickerDialog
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
import java.util.Calendar

private data class CalendarEvent(val date: String, val title: String, val type: String)

private data class Note(
    val id: Long, val title: String, val body: String, val category: String,
    val tags: String, val createdAt: Long, val updatedAt: Long
)

private class NotesDb(context: android.content.Context) :
    SQLiteOpenHelper(context, "daftarche.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE notes(
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            title TEXT NOT NULL, body TEXT NOT NULL, category TEXT NOT NULL,
            tags TEXT NOT NULL, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL
        )""")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}
    fun save(id: Long?, title: String, body: String, category: String, tags: String) {
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put("title", title); put("body", body); put("category", category)
            put("tags", tags); put("updated_at", now)
            if (id == null) put("created_at", now)
        }
        if (id == null) writableDatabase.insert("notes", null, values)
        else writableDatabase.update("notes", values, "id=?", arrayOf(id.toString()))
    }
    fun delete(id: Long) { writableDatabase.delete("notes", "id=?", arrayOf(id.toString())) }
    fun all(query: String = "", category: String = "همه", mode: String = "همه موارد",
             fromDate: Long? = null, toDateExclusive: Long? = null) : List<Note> {
        val out = mutableListOf<Note>()
        val sql = StringBuilder("SELECT * FROM notes WHERE 1=1")
        val args = mutableListOf<String>()
        if (category != "همه") { sql.append(" AND category=?"); args.add(category) }
        if (fromDate != null) { sql.append(" AND updated_at>=?"); args.add(fromDate.toString()) }
        if (toDateExclusive != null) { sql.append(" AND updated_at<?"); args.add(toDateExclusive.toString()) }
        if (query.isNotBlank()) {
            val fields = when (mode) {
                "عنوان" -> listOf("title")
                "متن یادداشت" -> listOf("body")
                "دسته‌بندی" -> listOf("category")
                "برچسب" -> listOf("tags")
                else -> listOf("title", "body", "category", "tags")
            }
            val clauses = fields.joinToString(" OR ") { "REPLACE(REPLACE($it,'ي','ی'),'ك','ک') LIKE ?" }
            sql.append(" AND ($clauses)")
            val q = "%${query.trim().replace('ي','ی').replace('ك','ک')}%"
            repeat(fields.size) { args.add(q) }
        }
        sql.append(" ORDER BY updated_at DESC")
        readableDatabase.rawQuery(sql.toString(), args.toTypedArray()).use { c ->
            while (c.moveToNext()) out.add(Note(
                c.getLong(0), c.getString(1), c.getString(2), c.getString(3),
                c.getString(4), c.getLong(5), c.getLong(6)
            ))
        }
        return out
    }
}

class MainActivity : android.app.Activity() {
    private lateinit var db: NotesDb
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
            setTextColor(Color.rgb(32, 75, 92)); gravity = Gravity.CENTER
            setPadding(8, 12, 8, 4)
        }
        val subtitle = TextView(this).apply {
            text = "یادداشت‌هایت را ثبت کن، مرتب کن و سریع پیدا کن"
            textSize = 13f; gravity = Gravity.CENTER
            setTextColor(Color.DKGRAY); setPadding(4, 0, 4, 14)
        }
        search = EditText(this).apply {
            hint = "جستجو در عنوان، متن، موضوع و برچسب…"
            textSize = 15f; setSingleLine(true)
            setPadding(14, 8, 14, 8)
            setBackgroundColor(Color.WHITE)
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
        root.addView(search, LinearLayout.LayoutParams(-1, 52))
        root.addView(category, LinearLayout.LayoutParams(-1, 48))
        root.addView(searchMode, LinearLayout.LayoutParams(-1, 44))
        root.addView(dateFilters, LinearLayout.LayoutParams(-1, 48))
        root.addView(events, LinearLayout.LayoutParams(-1, 48))
        root.addView(add, LinearLayout.LayoutParams(-1, 52))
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

    private fun chooseDate(isStart: Boolean) {
        val now = Calendar.getInstance()
        val initial = (if (isStart) fromDate else toDateExclusive)?.let {
            Calendar.getInstance().apply { timeInMillis = it }
        } ?: now
        DatePickerDialog(this, { _, year, month, day ->
            val selected = Calendar.getInstance().apply {
                set(year, month, day, 0, 0, 0)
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
        }, initial.get(Calendar.YEAR), initial.get(Calendar.MONTH), initial.get(Calendar.DAY_OF_MONTH)).show()
    }

    private fun persianDate(time: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = time }
        val gy = cal.get(Calendar.YEAR)
        val gm = cal.get(Calendar.MONTH) + 1
        val gd = cal.get(Calendar.DAY_OF_MONTH)
        val gDays = intArrayOf(0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)
        var jy = if (gy > 1600) 979 else 0
        val baseYear = if (gy > 1600) gy - 1600 else gy - 621
        val gy2 = if (gm > 2) gy + 1 else gy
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



    private fun showEventsCalendar() {
        val events = listOf(
            CalendarEvent("۱ فروردین", "آغاز نوروز", "ملی"),
            CalendarEvent("۱۲ فروردین", "روز جمهوری اسلامی ایران", "ملی"),
            CalendarEvent("۱۳ فروردین", "روز طبیعت", "ملی"),
            CalendarEvent("۲۰ فروردین", "روز ملی فناوری هسته‌ای", "ملی"),
            CalendarEvent("۱ اردیبهشت", "روز بزرگداشت سعدی", "ادبی و تاریخی"),
            CalendarEvent("۱۰ اردیبهشت", "روز ملی خلیج فارس", "ملی"),
            CalendarEvent("۲۵ اردیبهشت", "روز بزرگداشت فردوسی", "ادبی و تاریخی"),
            CalendarEvent("۱۴ خرداد", "رحلت امام خمینی (ره)", "تاریخی"),
            CalendarEvent("۱۵ خرداد", "قیام ۱۵ خرداد", "تاریخی"),
            CalendarEvent("۱۴ تیر", "روز قلم", "فرهنگی"),
            CalendarEvent("۲۸ مرداد", "روز بزرگداشت ابوعلی سینا و روز پزشک", "ملی و تاریخی"),
            CalendarEvent("۲۷ شهریور", "روز شعر و ادب فارسی", "فرهنگی"),
            CalendarEvent("۱ مهر", "آغاز سال تحصیلی", "ملی"),
            CalendarEvent("۲۰ مهر", "روز بزرگداشت حافظ", "ادبی و تاریخی"),
            CalendarEvent("۱۳ آبان", "روز دانش‌آموز", "ملی و تاریخی"),
            CalendarEvent("۲۴ آبان", "روز کتاب و کتاب‌خوانی", "فرهنگی"),
            CalendarEvent("۱۶ آذر", "روز دانشجو", "ملی و تاریخی"),
            CalendarEvent("۵ اسفند", "روز مهندس", "ملی"),
            CalendarEvent("۱۵ اسفند", "روز درختکاری", "ملی"),
            CalendarEvent("۲۹ اسفند", "روز ملی شدن صنعت نفت ایران", "ملی و تاریخی")
        )
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(16, 8, 16, 8) }
        val searchEvents = EditText(this).apply { hint = "جستجو در نام، تاریخ یا نوع مناسبت…" }
        val filter = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf("همه مناسبت‌ها", "ملی", "تاریخی", "ادبی و تاریخی", "فرهنگی", "ملی و تاریخی"))
        }
        val resultList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply { addView(resultList) }
        panel.addView(searchEvents)
        panel.addView(filter)
        panel.addView(scroll, LinearLayout.LayoutParams(-1, 500))
        fun render() {
            resultList.removeAllViews()
            val q = searchEvents.text.toString().trim().replace('ي','ی').replace('ك','ک')
            val type = filter.selectedItem?.toString() ?: "همه مناسبت‌ها"
            val found = events.filter {
                (type == "همه مناسبت‌ها" || it.type == type) &&
                (q.isBlank() || it.title.replace('ي','ی').replace('ك','ک').contains(q, true) ||
                    it.date.contains(q, true) || it.type.contains(q, true))
            }
            if (found.isEmpty()) resultList.addView(TextView(this).apply {
                text = "مناسبتی پیدا نشد."; gravity = Gravity.CENTER; setPadding(12, 24, 12, 24)
            })
            found.forEach { e ->
                resultList.addView(TextView(this).apply {
                    text = "\${e.date}  •  \${e.type}\\n\${e.title}"
                    textSize = 15f; setTextColor(Color.rgb(32,75,92))
                    setPadding(14, 14, 14, 14); setBackgroundColor(Color.WHITE)
                }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 8 })
            }
        }
        searchEvents.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { render() }
            override fun afterTextChanged(s: Editable?) {}
        })
        filter.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) { render() }
        }
        AlertDialog.Builder(this).setTitle("تقویم مناسبت‌ها").setView(panel).setPositiveButton("بستن", null).show()
        render()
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
            card.setOnClickListener { editNote(note) }
            card.setOnLongClickListener {
                AlertDialog.Builder(this).setTitle("حذف یادداشت")
                    .setMessage("این یادداشت حذف شود؟")
                    .setNegativeButton("انصراف", null)
                    .setPositiveButton("حذف") { _, _ -> db.delete(note.id); refresh() }
                    .show()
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
        panel.addView(title); panel.addView(body); panel.addView(cat); panel.addView(tags)
        val scroll = ScrollView(this).apply { addView(panel) }
        AlertDialog.Builder(this)
            .setTitle(if (note == null) "یادداشت تازه" else "ویرایش یادداشت")
            .setView(scroll)
            .setNegativeButton("انصراف", null)
            .setPositiveButton("ذخیره") { _, _ ->
                val t = title.text.toString().trim()
                val b = body.text.toString().trim()
                if (t.isNotBlank() || b.isNotBlank()) {
                    db.save(note?.id, t, b, cat.selectedItem.toString(), tags.text.toString().trim())
                    refresh()
                } else Toast.makeText(this, "عنوان یا متن یادداشت را وارد کن", Toast.LENGTH_SHORT).show()
            }.show()
    }

    override fun onDestroy() { db.close(); super.onDestroy() }
}

package ir.javademorady.daftarche

import android.app.AlertDialog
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
import android.icu.util.PersianCalendar
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    fun all(query: String = "", category: String = "همه") : List<Note> {
        val out = mutableListOf<Note>()
        val sql = StringBuilder("SELECT * FROM notes WHERE 1=1")
        val args = mutableListOf<String>()
        if (category != "همه") { sql.append(" AND category=?"); args.add(category) }
        if (query.isNotBlank()) {
            sql.append(" AND (title LIKE ? OR body LIKE ? OR category LIKE ? OR tags LIKE ?)")
            val q = "%${query.trim()}%"
            repeat(4) { args.add(q) }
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
    private lateinit var search: EditText
    private lateinit var category: Spinner
    private var currentCategory = "همه"
    private val categories = listOf("همه", "شخصی", "کاری", "آموزشی", "ایده‌ها", "روزانه", "خانواده", "متفرقه")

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
            textSize = 15f; singleLine = true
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
        val add = Button(this).apply {
            text = "＋ یادداشت تازه"
            textSize = 16f; setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(32, 105, 117))
            setOnClickListener { editNote(null) }
        }
        val count = TextView(this).apply {
            textSize = 13f; setTextColor(Color.GRAY); setPadding(4, 12, 4, 6)
            tag = "count"
        }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply { addView(list) }
        root.addView(header)
        root.addView(subtitle)
        root.addView(search, LinearLayout.LayoutParams(-1, 52))
        root.addView(category, LinearLayout.LayoutParams(-1, 48))
        root.addView(add, LinearLayout.LayoutParams(-1, 52))
        root.addView(count)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { refresh() }
            override fun afterTextChanged(s: Editable?) {}
        })
        refresh()
    }

    private fun persianDate(time: Long): String {
        val cal = PersianCalendar().apply { timeInMillis = time }
        val months = arrayOf("فروردین","اردیبهشت","خرداد","تیر","مرداد","شهریور","مهر","آبان","آذر","دی","بهمن","اسفند")
        val weekdays = arrayOf("یکشنبه","دوشنبه","سه‌شنبه","چهارشنبه","پنجشنبه","جمعه","شنبه")
        val dayOfWeek = cal.get(PersianCalendar.DAY_OF_WEEK) - 1
        return "${weekdays[dayOfWeek.coerceIn(0,6)]}، ${cal.get(PersianCalendar.DAY_OF_MONTH)} ${months[cal.get(PersianCalendar.MONTH)]} ${cal.get(PersianCalendar.YEAR)}"
    }

    private fun refresh() {
        if (!::list.isInitialized) return
        list.removeAllViews()
        val notes = db.all(search.text?.toString() ?: "", currentCategory)
        findViewById<View>(android.R.id.content).findViewWithTag<TextView>("count")?.text =
            "${notes.size} یادداشت"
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

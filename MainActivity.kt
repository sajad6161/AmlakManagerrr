package ir.amlak.manager

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Color
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.*

private const val BG = 0xFF101010.toInt()
private const val PANEL = 0xFF1C1C1C.toInt()
private const val GOLD = 0xFFD4AF37.toInt()
private const val WHITE = 0xFFF4F1E8.toInt()
private const val MUTED = 0xFFAAA49A.toInt()

data class PropertyFile(val id: Long, val title: String, val deal: String, val kind: String, val area: String,
                        val meters: Int, val price: Long, val deposit: Long, val rent: Long,
                        val phone: String, val notes: String, val favorite: Boolean)

class PropertyDb(context: android.content.Context) : SQLiteOpenHelper(context, "amlak_local.db", null, 2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE properties (
            id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, deal TEXT NOT NULL, kind TEXT NOT NULL,
            area TEXT NOT NULL, meters INTEGER NOT NULL, price INTEGER NOT NULL, deposit INTEGER NOT NULL,
            rent INTEGER NOT NULL, phone TEXT NOT NULL, notes TEXT NOT NULL, favorite INTEGER NOT NULL DEFAULT 0
        )""")
        db.execSQL("CREATE TABLE property_images (id INTEGER PRIMARY KEY AUTOINCREMENT, property_id INTEGER NOT NULL, path TEXT NOT NULL, FOREIGN KEY(property_id) REFERENCES properties(id) ON DELETE CASCADE)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL("CREATE TABLE IF NOT EXISTS property_images (id INTEGER PRIMARY KEY AUTOINCREMENT, property_id INTEGER NOT NULL, path TEXT NOT NULL, FOREIGN KEY(property_id) REFERENCES properties(id) ON DELETE CASCADE)")
    }
    fun save(values: ContentValues, id: Long? = null) {
        if (id == null) writableDatabase.insert("properties", null, values)
        else writableDatabase.update("properties", values, "id=?", arrayOf(id.toString()))
    }
    fun toggle(id: Long, favorite: Boolean) { val v = ContentValues().apply { put("favorite", if (favorite) 1 else 0) }; writableDatabase.update("properties", v, "id=?", arrayOf(id.toString())) }
    fun delete(id: Long) { writableDatabase.delete("property_images", "property_id=?", arrayOf(id.toString())); writableDatabase.delete("properties", "id=?", arrayOf(id.toString())) }
    fun addImage(propertyId: Long, path: String) { writableDatabase.insert("property_images", null, ContentValues().apply { put("property_id", propertyId); put("path", path) }) }
    fun images(propertyId: Long): List<String> {
        val out = mutableListOf<String>()
        readableDatabase.rawQuery("SELECT path FROM property_images WHERE property_id=? ORDER BY id", arrayOf(propertyId.toString())).use { c -> while (c.moveToNext()) out += c.getString(0) }
        return out
    }
    fun removeImage(path: String) { writableDatabase.delete("property_images", "path=?", arrayOf(path)) }
    fun all(): List<PropertyFile> {
        val out = mutableListOf<PropertyFile>()
        readableDatabase.rawQuery("SELECT * FROM properties ORDER BY id DESC", null).use { c ->
            while (c.moveToNext()) out += PropertyFile(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4), c.getInt(5), c.getLong(6), c.getLong(7), c.getLong(8), c.getString(9), c.getString(10), c.getInt(11) == 1)
        }
        return out
    }
}

class MainActivity : Activity() {
    private lateinit var db: PropertyDb
    private val REQ_PICK_IMAGES = 4101
    private val REQ_BACKUP = 4102
    private val REQ_RESTORE = 4103
    private var imageTargetId: Long? = null
    private lateinit var list: LinearLayout
    private lateinit var stats: TextView
    private lateinit var search: EditText
    private var favoritesOnly = false
    private var current = listOf<PropertyFile>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BG; window.navigationBarColor = BG
        db = PropertyDb(this)
        buildHome()
        refresh()
    }

    private fun buildHome() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(BG); layoutDirection = View.LAYOUT_DIRECTION_RTL; setPadding(18, 18, 18, 12) }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val titleBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        titleBox.addView(label("مدیریت فایل املاک", 23, GOLD, true))
        titleBox.addView(label("آرشیو شخصی و آفلاین املاک", 12, MUTED))
        header.addView(titleBox)
        val add = button("＋ ثبت فایل", GOLD, BG) { showEditor(null) }
        header.addView(add)
        root.addView(header)
        val utilityRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, 10, 0, 10) }
        utilityRow.addView(button("⬆ پشتیبان‌گیری", 0xFF302A1B.toInt(), GOLD) { startBackup() }, LinearLayout.LayoutParams(0, -2, 1f))
        utilityRow.addView(space(8))
        utilityRow.addView(button("⬇ بازیابی", 0xFF302A1B.toInt(), GOLD) { startRestore() }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(utilityRow)
        stats = label("", 13, WHITE); stats.setPadding(0, 18, 0, 12); root.addView(stats)
        search = EditText(this).apply {
            hint = "جستجو: محله، نوع ملک، توضیحات..."; setHintTextColor(MUTED); setTextColor(WHITE); textSize = 14f
            setSingleLine(true); inputType = InputType.TYPE_CLASS_TEXT; setPadding(14, 12, 14, 12)
            setBackgroundColor(PANEL); layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        root.addView(search, LinearLayout.LayoutParams(-1, -2))
        search.addTextChangedListener(SimpleWatcher { refresh() })
        val filters = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, 10, 0, 10) }
        filters.addView(button("همه فایل‌ها", PANEL, WHITE) { favoritesOnly = false; refresh() }, LinearLayout.LayoutParams(0, -2, 1f))
        filters.addView(space(8))
        filters.addView(button("★ منتخب‌ها", PANEL, GOLD) { favoritesOnly = true; refresh() }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(filters)
        val scroll = ScrollView(this).apply { isFillViewport = true }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 2, 0, 20) }
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    private fun refresh() {
        if (!::list.isInitialized) return
        val q = search.text?.toString()?.trim().orEmpty()
        current = db.all().filter { (!favoritesOnly || it.favorite) && (q.isBlank() || listOf(it.title, it.area, it.kind, it.deal, it.phone, it.notes).any { s -> s.contains(q, true) }) }
        val all = db.all()
        stats.text = "${all.size} فایل ثبت‌شده     •     ${all.count { it.favorite }} منتخب"
        list.removeAllViews()
        if (current.isEmpty()) {
            val empty = label(if (q.isBlank()) "هنوز فایلی ثبت نشده است.\nاز دکمه «ثبت فایل» شروع کنید." else "موردی با این مشخصات پیدا نشد.", 15, MUTED)
            empty.gravity = Gravity.CENTER; empty.setPadding(12, 55, 12, 55); list.addView(empty)
        } else current.forEach { item -> list.addView(fileCard(item)) }
    }

    private fun fileCard(p: PropertyFile): View {
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(15, 13, 15, 13); setBackgroundColor(PANEL); layoutDirection = View.LAYOUT_DIRECTION_RTL }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(label(p.title, 17, WHITE, true), LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(label(if (p.favorite) "★" else "☆", 22, GOLD).apply { setOnClickListener { db.toggle(p.id, !p.favorite); refresh() } })
        card.addView(top)
        card.addView(label("${p.deal}  •  ${p.kind}  •  ${p.area}", 13, MUTED))
        card.addView(label("${p.meters} متر  •  ${money(p.price)} تومان", 14, GOLD, true))
        if (p.deposit > 0 || p.rent > 0) card.addView(label("رهن: ${money(p.deposit)}  |  اجاره: ${money(p.rent)} تومان", 13, WHITE))
        if (p.phone.isNotBlank()) card.addView(label("تماس: ${p.phone}", 13, MUTED))
        if (p.notes.isNotBlank()) card.addView(label(p.notes, 12, MUTED))
        val photoCount = db.images(p.id).size
        card.addView(label("📷 ${photoCount} تصویر", 12, GOLD))
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END; setPadding(0, 8, 0, 0) }
        actions.addView(button("تصاویر", 0xFF33302A.toInt(), GOLD) { showGallery(p) })
        actions.addView(space(6))
        actions.addView(button("ویرایش", 0xFF33302A.toInt(), GOLD) { showEditor(p) })
        actions.addView(space(6))
        actions.addView(button("حذف", 0xFF3A2424.toInt(), 0xFFFFB4AB.toInt()) {
            AlertDialog.Builder(this).setMessage("این فایل حذف شود؟").setNegativeButton("انصراف", null).setPositiveButton("حذف") { _, _ -> db.delete(p.id); refresh() }.show()
        })
        card.addView(actions)
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, 10) }; wrap.addView(card)
        return wrap
    }

    private fun showGallery(p: PropertyFile) {
        val paths = db.images(p.id).filter { File(it).exists() }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(18, 8, 18, 8); layoutDirection = View.LAYOUT_DIRECTION_RTL }
        body.addView(button("＋ افزودن عکس", 0xFF302A1B.toInt(), GOLD) { imageTargetId = p.id; pickImages() })
        if (paths.isEmpty()) body.addView(label("هنوز تصویری برای این ملک ثبت نشده است.", 13, MUTED).apply { setPadding(0, 14, 0, 14) })
        paths.forEach { path ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, 8, 0, 8) }
            val imageFile = File(path)
            val thumb = ImageView(this).apply {
                setImageBitmap(BitmapFactory.decodeFile(path))
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = LinearLayout.LayoutParams(76, 76)
            }
            row.addView(thumb)
            row.addView(label(imageFile.name, 11, WHITE), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = 10 })
            row.addView(button("حذف", 0xFF3A2424.toInt(), 0xFFFFB4AB.toInt()) {
                File(path).delete(); db.removeImage(path); showGallery(p)
            })
            body.addView(row)
        }
        val scroll = ScrollView(this).apply { addView(body) }
        AlertDialog.Builder(this).setTitle("گالری تصاویر: ${p.title}").setView(scroll).setPositiveButton("بستن", null).show()
    }

    private fun pickImages() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "image/*"; putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        startActivityForResult(intent, REQ_PICK_IMAGES)
    }

    private fun copySelectedImage(uri: Uri, propertyId: Long) {
        try {
            val dir = File(filesDir, "property_images/$propertyId").apply { mkdirs() }
            val ext = contentResolver.getType(uri)?.substringAfterLast('/')?.let { ".$it" } ?: ".jpg"
            val dest = File(dir, "${System.currentTimeMillis()}_${(0..9999).random()}$ext")
            contentResolver.openInputStream(uri)?.use { input -> FileOutputStream(dest).use { output -> input.copyTo(output) } }
            if (dest.exists() && dest.length() > 0) db.addImage(propertyId, dest.absolutePath) else dest.delete()
        } catch (_: Exception) { Toast.makeText(this, "ذخیره تصویر ناموفق بود", Toast.LENGTH_SHORT).show() }
    }

    private fun startBackup() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "application/zip"
            putExtra(Intent.EXTRA_TITLE, "AmlakManager_Backup_${System.currentTimeMillis()}.zip")
        }
        startActivityForResult(intent, REQ_BACKUP)
    }

    private fun writeZipFile(zip: ZipOutputStream, file: File, entryName: String) {
        if (!file.exists()) return
        if (file.isDirectory) file.listFiles()?.forEach { child -> writeZipFile(zip, child, "$entryName/${child.name}") }
        else {
            zip.putNextEntry(ZipEntry(entryName)); FileInputStream(file).use { it.copyTo(zip) }; zip.closeEntry()
        }
    }

    private fun startRestore() {
        AlertDialog.Builder(this).setTitle("بازیابی پشتیبان")
            .setMessage("با بازیابی، اطلاعات فعلی جایگزین اطلاعات داخل نسخه پشتیبان می‌شود. قبل از ادامه، از اطلاعات فعلی نسخه پشتیبان بگیرید.")
            .setNegativeButton("انصراف", null).setPositiveButton("انتخاب فایل پشتیبان") { _, _ ->
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "application/zip" }
                startActivityForResult(intent, REQ_RESTORE)
            }.show()
    }

    private fun restoreZip(uri: Uri) {
        val staging = File(cacheDir, "restore_${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            contentResolver.openInputStream(uri)?.use { input -> ZipInputStream(input).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val out = File(staging, entry.name).canonicalFile
                    if (!out.path.startsWith(staging.canonicalPath + File.separator)) throw Exception("مسیر نامعتبر در فایل پشتیبان")
                    if (entry.isDirectory) out.mkdirs() else {
                        out.parentFile?.mkdirs(); FileOutputStream(out).use { zip.copyTo(it) }
                    }
                    zip.closeEntry(); entry = zip.nextEntry
                }
            } }
            val stagedDb = File(staging, "amlak_local.db")
            if (!stagedDb.exists()) throw Exception("فایل پایگاه داده در پشتیبان پیدا نشد")
            val check = SQLiteDatabase.openDatabase(stagedDb.path, null, SQLiteDatabase.OPEN_READONLY)
            check.rawQuery("SELECT COUNT(*) FROM properties", null).use { if (!it.moveToFirst()) throw Exception("پایگاه داده نامعتبر است") }
            check.close()
            db.close()
            File(getDatabasePath("amlak_local.db").path + "-wal").delete()
            File(getDatabasePath("amlak_local.db").path + "-shm").delete()
            File(staging, "amlak_local.db").copyTo(getDatabasePath("amlak_local.db"), overwrite = true)
            val sourceImages = File(staging, "property_images")
            val targetImages = File(filesDir, "property_images")
            targetImages.deleteRecursively()
            if (sourceImages.exists()) sourceImages.copyRecursively(targetImages, overwrite = true)
            db = PropertyDb(this)
            db.writableDatabase
            refresh()
            Toast.makeText(this, "بازیابی با موفقیت انجام شد", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            db = PropertyDb(this)
            Toast.makeText(this, "بازیابی ناموفق بود: ${e.message ?: "فایل نامعتبر"}", Toast.LENGTH_LONG).show()
        } finally { staging.deleteRecursively() }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data?.data == null && data?.clipData == null) return
        when (requestCode) {
            REQ_PICK_IMAGES -> {
                val id = imageTargetId ?: return
                val clip = data.clipData
                if (clip != null) for (i in 0 until clip.itemCount) copySelectedImage(clip.getItemAt(i).uri, id)
                else data.data?.let { copySelectedImage(it, id) }
                refresh()
                val property = db.all().firstOrNull { it.id == id }
                if (property != null) showGallery(property)
            }
            REQ_BACKUP -> {
                try {
                    val uri = data.data ?: return
                    contentResolver.openOutputStream(uri)?.use { stream -> ZipOutputStream(stream).use { zip ->
                        writeZipFile(zip, getDatabasePath("amlak_local.db"), "amlak_local.db")
                        writeZipFile(zip, File(filesDir, "property_images"), "property_images")
                    } }
                    Toast.makeText(this, "نسخه پشتیبان با موفقیت ذخیره شد", Toast.LENGTH_LONG).show()
                } catch (_: Exception) { Toast.makeText(this, "تهیه نسخه پشتیبان ناموفق بود", Toast.LENGTH_LONG).show() }
            }
            REQ_RESTORE -> data.data?.let { restoreZip(it) }
        }
    }

    private fun showEditor(p: PropertyFile?) {
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(20, 8, 20, 4); layoutDirection = View.LAYOUT_DIRECTION_RTL }
        val title = field("عنوان فایل", p?.title.orEmpty())
        val area = field("منطقه و محله", p?.area.orEmpty())
        val meters = field("متراژ (متر)", p?.meters?.toString().orEmpty(), true)
        val price = field("قیمت کل (تومان؛ برای اجاره صفر بگذارید)", p?.price?.toString().orEmpty(), true)
        val deposit = field("مبلغ رهن (تومان)", p?.deposit?.toString().orEmpty(), true)
        val rent = field("اجاره ماهانه (تومان)", p?.rent?.toString().orEmpty(), true)
        val phone = field("شماره تماس", p?.phone.orEmpty(), true)
        val notes = field("توضیحات", p?.notes.orEmpty())
        val deal = Spinner(this).apply { adapter = adapter(listOf("فروش", "رهن و اجاره", "پیش‌فروش")); setSelection(listOf("فروش", "رهن و اجاره", "پیش‌فروش").indexOf(p?.deal).coerceAtLeast(0)) }
        val kind = Spinner(this).apply { adapter = adapter(listOf("آپارتمان", "خانه", "زمین", "مغازه", "ویلا", "اداری")); setSelection(listOf("آپارتمان", "خانه", "زمین", "مغازه", "ویلا", "اداری").indexOf(p?.kind).coerceAtLeast(0)) }
        form.addView(label("نوع معامله", 12, GOLD)); form.addView(deal)
        form.addView(label("نوع ملک", 12, GOLD)); form.addView(kind)
        listOf(title, area, meters, price, deposit, rent, phone, notes).forEach { form.addView(it) }
        val scroll = ScrollView(this); scroll.addView(form)
        AlertDialog.Builder(this).setTitle(if (p == null) "ثبت فایل جدید" else "ویرایش فایل").setView(scroll)
            .setNegativeButton("انصراف", null).setPositiveButton("ذخیره", null).create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(GOLD)
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        if (title.text.toString().isBlank() || area.text.toString().isBlank()) { Toast.makeText(this, "عنوان و منطقه را وارد کنید", Toast.LENGTH_SHORT).show(); return@setOnClickListener }
                        val v = ContentValues().apply {
                            put("title", title.text.toString().trim()); put("area", area.text.toString().trim())
                            put("deal", deal.selectedItem.toString()); put("kind", kind.selectedItem.toString())
                            put("meters", meters.text.toString().toIntOrNull() ?: 0); put("price", price.text.toString().toLongOrNull() ?: 0L)
                            put("deposit", deposit.text.toString().toLongOrNull() ?: 0L); put("rent", rent.text.toString().toLongOrNull() ?: 0L)
                            put("phone", phone.text.toString().trim()); put("notes", notes.text.toString().trim())
                            put("favorite", if (p?.favorite == true) 1 else 0)
                        }
                        db.save(v, p?.id); dialog.dismiss(); refresh()
                    }
                }
                dialog.show()
            }
    }

    private fun field(hintText: String, value: String, numeric: Boolean = false) = EditText(this).apply {
        hint = hintText; setHintTextColor(MUTED); setTextColor(WHITE); textSize = 14f; setText(value)
        inputType = if (numeric) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_CLASS_TEXT
        setSingleLine(hintText != "توضیحات"); setPadding(8, 10, 8, 10); layoutDirection = View.LAYOUT_DIRECTION_RTL
    }
    private fun adapter(items: List<String>) = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, items)
    private fun label(text: String, size: Int, color: Int, bold: Boolean = false) = TextView(this).apply {
        this.text = text; textSize = size.toFloat(); setTextColor(color); gravity = Gravity.RIGHT
        if (bold) setTypeface(typeface, Typeface.BOLD); setPadding(0, 4, 0, 4)
    }
    private fun button(text: String, bg: Int, fg: Int, action: () -> Unit) = TextView(this).apply {
        this.text = text; textSize = 13f; setTextColor(fg); setBackgroundColor(bg); gravity = Gravity.CENTER
        setPadding(13, 12, 13, 12); setOnClickListener { action() }
    }
    private fun space(width: Int) = View(this).apply { layoutParams = LinearLayout.LayoutParams(width, 1) }
    private fun money(n: Long) = String.format("%,d", n).replace(',', '٬')
}

private class SimpleWatcher(val changed: () -> Unit) : android.text.TextWatcher {
    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { changed() }
    override fun afterTextChanged(s: android.text.Editable?) {}
}

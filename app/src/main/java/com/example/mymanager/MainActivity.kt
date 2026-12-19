package com.example.mymanager

import android.app.Activity
import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

class MainActivity : Activity() {

    private var allApps: List<ApplicationInfo> = emptyList()
    private var shown: List<ApplicationInfo> = emptyList()
    private val labels = HashMap<String, String>()
    private lateinit var listView: ListView
    private val adapter = AppAdapter()
    private val backStack = ArrayList<() -> Unit>()
    private var zip: ZipFile? = null
    private val hexPage = 2048

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pm = packageManager
        val apps = pm.getInstalledApplications(0)
        apps.forEach { labels[it.packageName] = it.loadLabel(pm).toString() }
        allApps = apps.sortedBy { labels[it.packageName]!!.lowercase() }
        showMain()
    }

    override fun onBackPressed() {
        if (backStack.isNotEmpty()) {
            backStack.removeAt(backStack.size - 1).invoke()
        } else {
            super.onBackPressed()
        }
    }

    private fun toast(m: String) {
        Toast.makeText(this, m, Toast.LENGTH_LONG).show()
    }

    private fun sizeText(size: Long): String {
        if (size < 0) return "?"
        if (size < 1024) return "$size B"
        if (size < 1048576) return "${size / 1024} KB"
        return "${size / 1048576} MB"
    }

    private fun showMain() {
        shown = allApps

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(24, 64, 24, 24)

        val pick = Button(this)
        pick.text = "APK ফাইল খুলুন"
        pick.setOnClickListener {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
            i.addCategory(Intent.CATEGORY_OPENABLE)
            i.type = "*/*"
            startActivityForResult(i, 1)
        }

        val tip = TextView(this)
        tip.text = "ট্যাপ: APK সেভ | চেপে ধরুন: ভেতরের ফাইল দেখুন"
        tip.textSize = 12f

        val search = EditText(this)
        search.hint = "অ্যাপ খুঁজুন"
        listView = ListView(this)
        listView.adapter = adapter

        root.addView(pick)
        root.addView(tip)
        root.addView(search)
        root.addView(
            listView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(root)
        adapter.notifyDataSetChanged()

        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                val q = s.toString().trim().lowercase()
                shown = allApps.filter {
                    labels[it.packageName]!!.lowercase().contains(q) ||
                        it.packageName.lowercase().contains(q)
                }
                adapter.notifyDataSetChanged()
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })

        listView.setOnItemClickListener { _, _, pos, _ -> extract(shown[pos]) }
        listView.setOnItemLongClickListener { _, _, pos, _ ->
            openInstalled(shown[pos])
            true
        }
    }

    private fun openInstalled(app: ApplicationInfo) {
        try {
            val z = ZipFile(File(app.sourceDir))
            openZip(labels[app.packageName] ?: app.packageName, z)
        } catch (e: Exception) {
            toast("খুলতে ব্যর্থ: " + e.message)
        }
    }

    private fun openZip(title: String, z: ZipFile) {
        try { zip?.close() } catch (e: Exception) {}
        zip = z
        backStack.add { showMain() }
        showEntries(title)
    }

    private fun showEntries(title: String) {
        val z = zip ?: return
        val entries = z.entries().toList()
            .filter { !it.isDirectory }
            .sortedBy { it.name }
        var visible: List<ZipEntry> = entries

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(24, 64, 24, 24)

        val head = TextView(this)
        head.text = title + "  (" + entries.size + " ফাইল)"
        head.textSize = 16f
        head.setTypeface(null, Typeface.BOLD)

        val filter = EditText(this)
        filter.hint = "ফাইল খুঁজুন (যেমন .xml বা assets)"

        val lv = ListView(this)
        fun fill() {
            lv.adapter = ArrayAdapter(
                this,
                android.R.layout.simple_list_item_1,
                visible.map { it.name + "\n" + sizeText(it.size) }
            )
        }
        fill()

        root.addView(head)
        root.addView(filter)
        root.addView(
            lv,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(root)

        filter.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                val q = s.toString().trim().lowercase()
                visible = entries.filter { it.name.lowercase().contains(q) }
                fill()
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })

        lv.setOnItemClickListener { _, _, pos, _ -> showText(visible[pos], title) }
    }

    private fun showText(entry: ZipEntry, title: String) {
        val z = zip ?: return
        backStack.add { showEntries(title) }

        if (entry.size < 0 || entry.size > 300000) {
            showHex(entry, 0L)
            return
        }
        val bytes = try {
            z.getInputStream(entry).use { it.readBytes() }
        } catch (e: Exception) {
            backStack.removeAt(backStack.size - 1)
            toast("পড়তে ব্যর্থ: " + e.message)
            return
        }
        if (bytes.take(2000).any { it.toInt() == 0 }) {
            showHex(entry, 0L)
            return
        }

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(24, 64, 24, 24)

        val head = TextView(this)
        head.text = entry.name
        head.textSize = 14f
        head.setTypeface(null, Typeface.BOLD)

        val tv = TextView(this)
        tv.text = String(bytes, Charsets.UTF_8)
        tv.typeface = Typeface.MONOSPACE
        tv.textSize = 12f
        tv.setTextIsSelectable(true)
        tv.setPadding(8, 16, 8, 16)

        val sv = ScrollView(this)
        sv.addView(tv)

        root.addView(head)
        root.addView(
            sv,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(root)
    }

    private fun hexDump(buf: ByteArray, len: Int, base: Long): String {
        val sb = StringBuilder()
        var i = 0
        while (i < len) {
            sb.append(String.format("%08X  ", base + i))
            val n = minOf(8, len - i)
            for (j in 0 until 8) {
                if (j < n) {
                    sb.append(String.format("%02X ", buf[i + j].toInt() and 0xFF))
                } else {
                    sb.append("   ")
                }
            }
            sb.append(' ')
            for (j in 0 until n) {
                val c = buf[i + j].toInt() and 0xFF
                sb.append(if (c in 32..126) c.toChar() else '.')
            }
            sb.append('\n')
            i += 8
        }
        return sb.toString()
    }

    private fun showHex(entry: ZipEntry, offset: Long) {
        val z = zip ?: return
        val buf = ByteArray(hexPage)
        var len = 0
        try {
            z.getInputStream(entry).use { s ->
                var toSkip = offset
                while (toSkip > 0) {
                    val k = s.skip(toSkip)
                    if (k <= 0) break
                    toSkip -= k
                }
                while (len < hexPage) {
                    val r = s.read(buf, len, hexPage - len)
                    if (r < 0) break
                    len += r
                }
            }
        } catch (e: Exception) {
            toast("পড়তে ব্যর্থ: " + e.message)
            return
        }

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(24, 64, 24, 24)

        val head = TextView(this)
        head.text = entry.name + "\nHex Viewer | " + sizeText(entry.size) +
            " | অফসেট " + offset + " - " + (offset + len)
        head.textSize = 13f
        head.setTypeface(null, Typeface.BOLD)

        val prev = Button(this)
        prev.text = "◀ আগের"
        prev.setOnClickListener {
            if (offset > 0) showHex(entry, maxOf(0L, offset - hexPage))
        }
        val next = Button(this)
        next.text = "পরের ▶"
        next.setOnClickListener {
            if (len == hexPage) showHex(entry, offset + hexPage)
        }
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.addView(
            prev,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        bar.addView(
            next,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )

        val tv = TextView(this)
        tv.text = hexDump(buf, len, offset)
        tv.typeface = Typeface.MONOSPACE
        tv.textSize = 11f
        tv.setTextIsSelectable(true)
        tv.setPadding(4, 16, 4, 16)

        val sv = ScrollView(this)
        sv.addView(tv)

        root.addView(head)
        root.addView(bar)
        root.addView(
            sv,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(root)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 1 || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        toast("খোলা হচ্ছে...")
        try { zip?.close() } catch (e: Exception) {}
        zip = null
        Thread {
            try {
                val f = File(cacheDir, "picked.apk")
                contentResolver.openInputStream(uri)!!.use { i ->
                    f.outputStream().use { i.copyTo(it) }
                }
                val z = ZipFile(f)
                runOnUiThread { openZip(uri.lastPathSegment ?: "APK", z) }
            } catch (e: Exception) {
                runOnUiThread { toast("ব্যর্থ (APK/ZIP ফাইল নয়?): " + e.message) }
            }
        }.start()
    }

    inner class AppAdapter : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(position: Int) = shown[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val row = (convertView as? LinearLayout) ?: LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(8, 16, 8, 16)
                addView(ImageView(this@MainActivity), LinearLayout.LayoutParams(120, 120))
                addView(TextView(this@MainActivity).apply {
                    setPadding(24, 0, 0, 0)
                    textSize = 15f
                })
            }
            val app = shown[position]
            (row.getChildAt(0) as ImageView).setImageDrawable(app.loadIcon(packageManager))
            (row.getChildAt(1) as TextView).text =
                labels[app.packageName] + "\n" + app.packageName
            return row
        }
    }

    private fun extract(app: ApplicationInfo) {
        toast("এক্সট্রাক্ট হচ্ছে...")
        Thread {
            val msg = try {
                val paths = listOf(app.sourceDir) + (app.splitSourceDirs ?: emptyArray())
                var where = ""
                paths.forEachIndexed { i, p ->
                    val name = if (i == 0) "${app.packageName}.apk"
                    else "${app.packageName}_${File(p).name}"
                    where = saveFile(File(p), name)
                }
                "সেভ হয়েছে: " + where
            } catch (e: Exception) {
                "ব্যর্থ: " + e.message
            }
            runOnUiThread { toast(msg) }
        }.start()
    }

    private fun findExisting(name: String): Uri? {
        val rel = Environment.DIRECTORY_DOWNLOADS + "/MyManager/"
        contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Downloads._ID),
            MediaStore.Downloads.DISPLAY_NAME + "=? AND " +
                MediaStore.Downloads.RELATIVE_PATH + "=?",
            arrayOf(name, rel),
            null
        )?.use { c ->
            if (c.moveToFirst()) {
                return ContentUris.withAppendedId(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0)
                )
            }
        }
        return null
    }

    private fun saveFile(src: File, name: String): String {
        if (Build.VERSION.SDK_INT >= 29) {
            var out: OutputStream? = null
            val old = findExisting(name)
            if (old != null) {
                out = try {
                    contentResolver.openOutputStream(old, "wt")
                } catch (e: Exception) {
                    null
                }
            }
            if (out == null) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
                    put(
                        MediaStore.Downloads.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + "/MyManager"
                    )
                }
                val uri = contentResolver.insert(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI, values
                ) ?: throw Exception("ফাইল বানানো যায়নি")
                out = contentResolver.openOutputStream(uri)
                    ?: throw Exception("ফাইল খোলা যায়নি")
            }
            out.use { o -> src.inputStream().use { it.copyTo(o) } }
            return "Download/MyManager/$name"
        } else {
            val dir = getExternalFilesDir(null)!!
            src.copyTo(File(dir, name), true)
            return dir.path + "/" + name
        }
    }
}

package com.example.mymanager

import android.app.Activity
import android.content.ContentUris
import android.content.ContentValues
import android.content.pm.ApplicationInfo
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
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.OutputStream

class MainActivity : Activity() {

    private var allApps: List<ApplicationInfo> = emptyList()
    private var shown: List<ApplicationInfo> = emptyList()
    private val labels = HashMap<String, String>()
    private lateinit var listView: ListView
    private val adapter = AppAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val pm = packageManager
        val apps = pm.getInstalledApplications(0)
        apps.forEach { labels[it.packageName] = it.loadLabel(pm).toString() }
        allApps = apps.sortedBy { labels[it.packageName]!!.lowercase() }
        shown = allApps

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(24, 64, 24, 24)

        val search = EditText(this)
        search.hint = "অ্যাপ খুঁজুন"
        listView = ListView(this)
        listView.adapter = adapter

        root.addView(search)
        root.addView(
            listView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(root)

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
        Toast.makeText(this, "এক্সট্রাক্ট হচ্ছে...", Toast.LENGTH_SHORT).show()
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
            runOnUiThread { Toast.makeText(this, msg, Toast.LENGTH_LONG).show() }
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

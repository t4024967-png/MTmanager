package com.example.mymanager

import android.app.Activity
import android.content.ContentValues
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.text.Editable
import android.text.TextWatcher
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Toast
import java.io.File

class MainActivity : Activity() {

    private lateinit var allApps: List<ApplicationInfo>
    private var shown: List<ApplicationInfo> = emptyList()
    private lateinit var listView: ListView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val pm = packageManager
        allApps = pm.getInstalledApplications(0)
            .sortedBy { pm.getApplicationLabel(it).toString().lowercase() }
        shown = allApps

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(24, 64, 24, 24)

        val search = EditText(this)
        search.hint = "অ্যাপ খুঁজুন"
        listView = ListView(this)

        root.addView(search)
        root.addView(
            listView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(root)
        refresh()

        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                val q = s.toString().trim().lowercase()
                shown = allApps.filter {
                    pm.getApplicationLabel(it).toString().lowercase().contains(q) ||
                        it.packageName.lowercase().contains(q)
                }
                refresh()
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })

        listView.setOnItemClickListener { _, _, pos, _ -> extract(shown[pos]) }
    }

    private fun refresh() {
        val pm = packageManager
        val names = shown.map {
            pm.getApplicationLabel(it).toString() + "\n" + it.packageName
        }
        listView.adapter =
            ArrayAdapter(this, android.R.layout.simple_list_item_1, names)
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

    private fun saveFile(src: File, name: String): String {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
                put(
                    MediaStore.Downloads.RELATIVE_PATH,
                    Environment.DIRECTORY_DOWNLOADS + "/MyManager"
                )
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw Exception("ফাইল বানানো যায়নি")
            contentResolver.openOutputStream(uri)!!.use { out ->
                src.inputStream().use { it.copyTo(out) }
            }
            return "Download/MyManager/$name"
        } else {
            val dir = getExternalFilesDir(null)!!
            src.copyTo(File(dir, name), true)
            return dir.path + "/" + name
        }
    }
}

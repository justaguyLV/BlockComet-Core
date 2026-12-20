package dev.blockcomet.shell

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import com.google.gson.JsonParser
import dev.blockcomet.core.Downloader
import dev.blockcomet.core.Engine
import dev.blockcomet.core.LaunchConfig
import dev.blockcomet.core.Offline
import dev.blockcomet.core.Platform
import java.io.File

/**
 * A small shell around BlockComet Core: pick a version and a player name, and the engine downloads and
 * verifies the client, libraries and assets and builds the launch command. It does not start the game:
 * that needs an Android Java runtime and the native bridge, which are not part of the core yet.
 */
class MainActivity : Activity() {
    private val bg = Color.parseColor("#0F161C")
    private val panel = Color.parseColor("#1D2A35")
    private val accent = Color.parseColor("#1E88E5")
    private val text = Color.parseColor("#EAF2F8")
    private val dim = Color.parseColor("#9FB3C2")

    private lateinit var spinner: Spinner
    private lateinit var name: EditText
    private lateinit var assets: CheckBox
    private lateinit var go: Button
    private lateinit var status: TextView
    private lateinit var out: TextView
    private var versions: List<String> = emptyList()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun label(t: String, size: Float = 14f, color: Int = text, bold: Boolean = false) = TextView(this).apply {
        this.text = t; textSize = size; setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
        }
        col.addView(label("BlockComet Core", 24f, text, true))
        col.addView(label("Engine shell: downloads and checks a version, builds the launch command.", 13f, dim).apply {
            setPadding(0, dp(4), 0, dp(16))
        })

        col.addView(label("Minecraft version", 12f, dim))
        spinner = Spinner(this).apply { setBackgroundColor(panel) }
        col.addView(spinner, LinearLayout.LayoutParams(-1, dp(48)))

        col.addView(label("Player name (offline account)", 12f, dim).apply { setPadding(0, dp(14), 0, 0) })
        name = EditText(this).apply {
            setText("Player"); setTextColor(text); setBackgroundColor(panel)
            setPadding(dp(12), 0, dp(12), 0); inputType = InputType.TYPE_CLASS_TEXT
        }
        col.addView(name, LinearLayout.LayoutParams(-1, dp(48)))

        assets = CheckBox(this).apply {
            setText("Download assets (sounds and textures, several hundred MB)"); setTextColor(text)
        }
        col.addView(assets)

        go = Button(this).apply {
            setText("Prepare"); setTextColor(Color.WHITE); setBackgroundColor(accent); isEnabled = false
            setOnClickListener { prepare() }
        }
        col.addView(go, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(10) })

        status = label("Loading the version list...", 13f, dim).apply { setPadding(0, dp(14), 0, dp(6)) }
        col.addView(status)
        out = label("", 12f, text).apply { setTextIsSelectable(true); typeface = Typeface.MONOSPACE }
        col.addView(out)
        col.addView(label("The game itself cannot be started from this build yet.", 12f, dim).apply {
            setPadding(0, dp(18), 0, 0)
        })

        setContentView(ScrollView(this).apply { setBackgroundColor(bg); addView(col) })
        loadVersions()
    }

    private fun ui(f: () -> Unit) = runOnUiThread { f() }

    private fun loadVersions() = Thread {
        try {
            val arr = JsonParser.parseString(Downloader().getString(Engine.MANIFEST)).asJsonObject["versions"].asJsonArray
            versions = arr.map { it.asJsonObject }.filter { it["type"].asString == "release" }.map { it["id"].asString }
            ui {
                spinner.adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, versions) {
                    override fun getView(p: Int, v: View?, g: android.view.ViewGroup): View =
                        (super.getView(p, v, g) as TextView).apply { setTextColor(text) }
                }
                go.isEnabled = true
                status.text = "${versions.size} release versions."
            }
        } catch (e: Exception) {
            ui { status.text = "Could not load the version list: ${e.message}" }
        }
    }.start()

    private fun prepare() {
        val id = spinner.selectedItem as? String ?: return
        val player = name.text.toString().trim()
        if (!Offline.validName(player)) { status.text = "The name must be 3 to 16 letters, digits or underscores."; return }
        go.isEnabled = false
        out.text = ""
        status.text = "Starting..."
        Thread {
            try {
                val acc = Offline.account(player)
                val root = File(filesDir, "minecraft")
                val arch = if (Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()) "arm64" else "arm32"
                val r = Engine.prepare(
                    id, root.toPath(), Platform("linux", arch), withAssets = assets.isChecked,
                    base = { natives, index ->
                        LaunchConfig(
                            versionName = id, gameDir = File(root, "game").path, assetsDir = File(root, "assets").path,
                            assetsIndex = index, nativesDir = natives, playerName = acc.name, uuid = acc.uuid,
                        )
                    },
                    onProgress = { d, t -> if (d % 20 == 0 || d == t) ui { status.text = "Downloaded $d of $t files" } },
                )
                val mb = root.walkTopDown().filter { it.isFile }.sumOf { it.length() } / (1024 * 1024)
                ui {
                    status.text = "Done. $mb MB on disk, needs Java ${r.javaMajor}."
                    out.text = "java " + r.command.joinToString(" ")
                    go.isEnabled = true
                }
            } catch (e: Exception) {
                ui { status.text = "Failed: ${e.message}"; go.isEnabled = true }
            }
        }.start()
    }
}

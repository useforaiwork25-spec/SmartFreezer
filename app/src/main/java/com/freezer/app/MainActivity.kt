package com.freezer.app

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.ChipGroup
import rikka.shizuku.Shizuku

data class AppItem(
    val name: String,
    val packageName: String,
    val icon: Drawable,
    var isFrozen: Boolean
)

class MainActivity : AppCompatActivity() {

    private lateinit var tvStatus: TextView
    private lateinit var tvTotal: TextView
    private lateinit var tvActive: TextView
    private lateinit var tvFrozen: TextView
    private lateinit var etSearch: EditText
    private lateinit var chipGroup: ChipGroup
    private lateinit var recyclerView: RecyclerView

    private val allApps = mutableListOf<AppItem>()
    private val displayedApps = mutableListOf<AppItem>()
    private lateinit var adapter: AppAdapter

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { _, result ->
        updateShizukuStatus()
        if (result == PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Shizuku Ready!", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvStatus = findViewById(R.id.tvStatus)
        tvTotal = findViewById(R.id.tvTotal)
        tvActive = findViewById(R.id.tvActive)
        tvFrozen = findViewById(R.id.tvFrozen)
        etSearch = findViewById(R.id.etSearch)
        chipGroup = findViewById(R.id.chipGroup)
        recyclerView = findViewById(R.id.recyclerView)

        Shizuku.addRequestPermissionResultListener(permissionListener)

        adapter = AppAdapter(displayedApps) { app ->
            toggleFreeze(app)
        }
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = adapter

        tvStatus.setOnClickListener {
            if (Shizuku.pingBinder() && Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                Shizuku.requestPermission(100)
            } else if (!Shizuku.pingBinder()) {
                Toast.makeText(this, "Pehle Shizuku app start karein", Toast.LENGTH_SHORT).show()
            }
        }

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                applyFilter()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        chipGroup.setOnCheckedStateChangeListener { _, _ -> applyFilter() }

        updateShizukuStatus()
        loadApps()
    }

    override fun onResume() {
        super.onResume()
        updateShizukuStatus()
    }

    override fun onDestroy() {
        super.onDestroy()
        Shizuku.removeRequestPermissionResultListener(permissionListener)
    }

    private fun updateShizukuStatus() {
        when {
            !Shizuku.pingBinder() -> {
                tvStatus.text = "● Shizuku Off"
                tvStatus.setTextColor(Color.parseColor("#F87171"))
            }
            Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> {
                tvStatus.text = "● Tap to Allow"
                tvStatus.setTextColor(Color.parseColor("#FBBF24"))
            }
            else -> {
                tvStatus.text = "● Shizuku Ready"
                tvStatus.setTextColor(Color.parseColor("#4ADE80"))
            }
        }
    }

    private fun updateCounters() {
        val total = allApps.size
        val frozen = allApps.count { it.isFrozen }
        val active = total - frozen
        tvTotal.text = "Total: $total"
        tvActive.text = "Active: $active"
        tvFrozen.text = "Frozen: $frozen"
    }

    private fun loadApps() {
        Thread {
            val pm = packageManager
            val packages = pm.getInstalledApplications(PackageManager.GET_META_DATA)
            val list = packages.filter { app ->
                (app.flags and ApplicationInfo.FLAG_SYSTEM) == 0 && app.packageName != packageName
            }.map { app ->
                AppItem(
                    name = app.loadLabel(pm).toString(),
                    packageName = app.packageName,
                    icon = app.loadIcon(pm),
                    isFrozen = !app.enabled
                )
            }.sortedBy { it.name.lowercase() }

            runOnUiThread {
                allApps.clear()
                allApps.addAll(list)
                updateCounters()
                applyFilter()
            }
        }.start()
    }

    private fun applyFilter() {
        val query = etSearch.text.toString().trim().lowercase()
        val checkedId = chipGroup.checkedChipId

        val filtered = allApps.filter { app ->
            val matchesSearch = app.name.lowercase().contains(query) || app.packageName.lowercase().contains(query)
            val matchesTab = when (checkedId) {
                R.id.chipActive -> !app.isFrozen
                R.id.chipFrozen -> app.isFrozen
                else -> true
            }
            matchesSearch && matchesTab
        }

        displayedApps.clear()
        displayedApps.addAll(filtered)
        adapter.notifyDataSetChanged()
    }

    private fun toggleFreeze(app: AppItem) {
        if (!Shizuku.pingBinder() || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Pehle Shizuku chalu karke permission dein", Toast.LENGTH_SHORT).show()
            updateShizukuStatus()
            return
        }

        val cmd = if (app.isFrozen) {
            arrayOf("sh", "-c", "pm enable ${app.packageName}")
        } else {
            arrayOf("sh", "-c", "pm disable-user --user 0 ${app.packageName}")
        }

        Thread {
            val success = try {
                val method = Shizuku::class.java.getDeclaredMethod(
                    "newProcess",
                    Array<String>::class.java,
                    Array<String>::class.java,
                    String::class.java
                )
                method.isAccessible = true
                val process = method.invoke(null, cmd, null, null) as Process
                process.waitFor() == 0
            } catch (e: Exception) {
                false
            }

            runOnUiThread {
                if (success) {
                    app.isFrozen = !app.isFrozen
                    updateCounters()
                    applyFilter()
                    val msg = if (app.isFrozen) "${app.name} Frozen ❄️" else "${app.name} Unfrozen 🔓"
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Failed! Shizuku check karein", Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    inner class AppAdapter(
        private val items: List<AppItem>,
        private val onClick: (AppItem) -> Unit
    ) : RecyclerView.Adapter<AppAdapter.VH>() {

        inner class VH(view: View) : RecyclerView.ViewHolder(view) {
            val cardApp: MaterialCardView = view.findViewById(R.id.cardApp)
            val ivIcon: ImageView = view.findViewById(R.id.ivIcon)
            val tvName: TextView = view.findViewById(R.id.tvName)
            val tvPackage: TextView = view.findViewById(R.id.tvPackage)
            val tvFrozenTag: TextView = view.findViewById(R.id.tvFrozenTag)
            val btnCircleContainer: LinearLayout = view.findViewById(R.id.btnCircleContainer)
            val cardCircleBtn: MaterialCardView = view.findViewById(R.id.cardCircleBtn)
            val tvCircleIcon: TextView = view.findViewById(R.id.tvCircleIcon)
            val tvCircleLabel: TextView = view.findViewById(R.id.tvCircleLabel)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_app, parent, false)
            return VH(v)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val app = items[position]
            holder.ivIcon.setImageDrawable(app.icon)
            holder.tvName.text = app.name
            holder.tvPackage.text = app.packageName

            if (app.isFrozen) {
                holder.ivIcon.alpha = 0.45f
                holder.tvFrozenTag.visibility = View.VISIBLE
                holder.cardApp.setCardBackgroundColor(Color.parseColor("#0F172A"))
                holder.cardCircleBtn.setCardBackgroundColor(Color.parseColor("#14532D"))
                holder.cardCircleBtn.strokeColor = Color.parseColor("#22C55E")
                holder.tvCircleIcon.text = "🔓"
                holder.tvCircleLabel.text = "Unfreeze"
                holder.tvCircleLabel.setTextColor(Color.parseColor("#4ADE80"))
            } else {
                holder.ivIcon.alpha = 1.0f
                holder.tvFrozenTag.visibility = View.GONE
                holder.cardApp.setCardBackgroundColor(Color.parseColor("#121212"))
                holder.cardCircleBtn.setCardBackgroundColor(Color.parseColor("#172554"))
                holder.cardCircleBtn.strokeColor = Color.parseColor("#3B82F6")
                holder.tvCircleIcon.text = "❄️"
                holder.tvCircleLabel.text = "Freeze"
                holder.tvCircleLabel.setTextColor(Color.parseColor("#60A5FA"))
            }

            holder.btnCircleContainer.setOnClickListener { onClick(app) }
        }
    }
}

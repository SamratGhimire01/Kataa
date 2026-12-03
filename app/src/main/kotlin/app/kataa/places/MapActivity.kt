package app.kataa.places

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.inputmethod.EditorInfo
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import app.kataa.KataaApplication
import app.kataa.R
import app.kataa.core.model.Place
import app.kataa.core.model.PlaceOrigin
import app.kataa.triggers.Triggers
import app.kataa.ui.Look
import app.kataa.ui.Ui

/**
 * Pin a place on the map: drag the map under the pin, name it ("Gym", "Didi's house"), pick how close counts,
 * save. Reminders for that name ("remind me to pay fees when I reach the gym") then fire there. Also lists
 * "My places", where each can be moved or deleted.
 */
class MapActivity : ComponentActivity() {
    private val app get() = application as KataaApplication
    private lateinit var look: Look
    private lateinit var ui: Ui
    private lateinit var map: TileMapView
    private lateinit var name: EditText
    private lateinit var coords: TextView
    private lateinit var radiusText: TextView
    private lateinit var placesBox: LinearLayout
    private var editing: Place? = null
    private lateinit var results: LinearLayout

    /** A readable panel on top of the map: solid, not see-through, with a thin edge, so text is visible in every colour look. */
    private fun solid(radiusDp: Float = 16f): GradientDrawable = GradientDrawable().apply {
        setColor(Color.argb(246, Color.red(look.bg), Color.green(look.bg), Color.blue(look.bg)))
        cornerRadius = ui.dp(radiusDp)
        setStroke(ui.dpi(1f), Color.argb(90, Color.red(look.dim), Color.green(look.dim), Color.blue(look.dim)))
    }

    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res.values.any { it }) goToMe() else Toast.makeText(this, "Allow location to jump to where you are.", Toast.LENGTH_LONG).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        look = Look.current(this)
        restoreEditId = savedInstanceState?.getLong("editing", -1L) ?: -1L
        ui = Ui(this, look)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION") run { window.statusBarColor = Color.TRANSPARENT; window.navigationBarColor = Color.TRANSPARENT }
        WindowCompat.getInsetsController(window, window.decorView).apply { isAppearanceLightStatusBars = look.light; isAppearanceLightNavigationBars = look.light }

        val root = FrameLayout(this).apply { setBackgroundColor(look.bg) }
        map = TileMapView(this).apply { dark = !look.light; accent = look.accent; onMoved = { updateCoords() } }
        val mapParams = FrameLayout.LayoutParams(-1, -1)
        root.addView(map, mapParams)

        // Search pill on top of the map. Tapping it opens the full-screen search; the rest of the screen steps aside.
        val search = EditText(this).apply {
            hint = "Search a place or address"; setHintTextColor(look.dim); setTextColor(look.fg); textSize = 16f
            typeface = look.font(this@MapActivity, 600); isSingleLine = true; imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = solid(27f); setPadding(ui.dpi(48f), ui.dpi(12f), ui.dpi(18f), ui.dpi(12f))
            setOnEditorActionListener { v, _, _ -> searchPlaces(v.text.toString()); true }
            setOnFocusChangeListener { _, focused -> if (focused) setSearching(true) }
            setOnClickListener { setSearching(true) }
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) { if (searching && s?.toString() != lastSearched) showSearchList(s?.toString().orEmpty()) }
                override fun afterTextChanged(s: android.text.Editable?) {}
            })
        }
        searchBox = search
        val searchIcon = ui.icon(R.drawable.ic_search, 21f, look.dim)
        cancel = ui.text(16f, 800, look.accent).apply { text = "Cancel"; visibility = View.GONE; setOnClickListener { setSearching(false) } }
        val topBar = FrameLayout(this).apply {
            addView(search, FrameLayout.LayoutParams(-1, ui.dpi(54f)))
            addView(searchIcon, FrameLayout.LayoutParams(ui.dpi(21f), ui.dpi(21f), Gravity.CENTER_VERTICAL).apply { leftMargin = ui.dpi(18f) })
        }
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(topBar, LinearLayout.LayoutParams(0, -2, 1f))
            addView(cancel, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = ui.dpi(12f) })
        }
        val topParams = FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { leftMargin = ui.dpi(16f); rightMargin = ui.dpi(16f); topMargin = ui.dpi(12f) }

        // Full-screen search: your places first, then what the online search finds. Covers the map entirely.
        results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dpi(16f), 0, ui.dpi(16f), ui.dpi(24f)) }
        searchLayer = ScrollView(this).apply { setBackgroundColor(look.bg); visibility = View.GONE; addView(results) }
        val searchParams = FrameLayout.LayoutParams(-1, -1).apply { topMargin = ui.dpi(90f) }

        // The sheet: name, quick names, how close, save. Raw coordinates are never shown.
        name = EditText(this).apply {
            hint = "Name this place"; setHintTextColor(look.dim); setTextColor(look.fg); textSize = 18f
            typeface = look.font(this@MapActivity, 800); isSingleLine = true
            background = solid(18f); setPadding(ui.dpi(16f), ui.dpi(14f), ui.dpi(16f), ui.dpi(14f))
            setText(intent.getStringExtra(EXTRA_NAME) ?: "")
        }
        val quick = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            for (n in listOf("Home", "Work", "Gym", "Shop")) addView(ui.text(14f, 700, look.fg, Gravity.CENTER).apply {
                text = n; background = solid(18f); setPadding(ui.dpi(15f), ui.dpi(9f), ui.dpi(15f), ui.dpi(9f))
                setOnClickListener { name.setText(n); name.setSelection(n.length) }
                ui.pressable(this)
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = ui.dpi(8f) })
        }
        radiusText = ui.text(15f, 800)
        radiusValue = ui.text(18f, 800, look.accent, Gravity.END)
        walkText = ui.text(13.5f, 500, look.dim)
        val slider = android.widget.SeekBar(this).apply {
            max = (MAX_RADIUS - MIN_RADIUS) / STEP
            progress = (200 - MIN_RADIUS) / STEP
            progressTintList = android.content.res.ColorStateList.valueOf(look.accent)
            thumbTintList = android.content.res.ColorStateList.valueOf(look.accent)
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: android.widget.SeekBar?, p: Int, user: Boolean) { if (!user) return; map.pinRadiusM = (MIN_RADIUS + p * STEP).toDouble(); updateCoords() }
                override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
                override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
            })
        }
        radiusSlider = slider
        val save = ui.text(17f, 800, look.onAccent, Gravity.CENTER).apply {
            text = "Save place"; background = ui.accentFill(); setPadding(0, ui.dpi(17f), 0, ui.dpi(17f))
            setOnClickListener { savePlace() }; ui.pressable(this)
        }
        saveBtn = save
        myPlacesLink = ui.text(15f, 800, look.accent, Gravity.CENTER).apply {
            setPadding(0, ui.dpi(14f), 0, ui.dpi(2f)); setOnClickListener { if (editing != null) { setEditing(null); name.setText("") } else showMyPlaces(true) }
        }
        placesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        newPlace = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(ui.text(14f, 700, look.dim).apply { text = "Move the map to place the pin" })
            addView(name, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dpi(10f) })
            addView(quick, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dpi(12f) })
            addView(LinearLayout(this@MapActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(radiusText, LinearLayout.LayoutParams(0, -2, 1f)); addView(radiusValue, LinearLayout.LayoutParams(-2, -2))
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dpi(16f) })
            addView(slider, LinearLayout.LayoutParams(-1, ui.dpi(36f)))
            addView(walkText)
            addView(save, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dpi(14f) })
            addView(myPlacesLink, LinearLayout.LayoutParams(-1, -2))
        }
        myPlaces = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; visibility = View.GONE
            addView(LinearLayout(this@MapActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(ui.text(22f, 800).apply { text = "My places" }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(ui.text(15f, 800, look.accent).apply { text = "+ Add"; setPadding(ui.dpi(12f), ui.dpi(8f), 0, ui.dpi(8f)); setOnClickListener { showMyPlaces(false) } })
            })
            addView(ScrollView(this@MapActivity).apply { addView(placesBox) }, LinearLayout.LayoutParams(-1, ui.dpi(300f)).apply { topMargin = ui.dpi(10f) })
        }
        sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = solid(30f)
            setPadding(ui.dpi(20f), ui.dpi(12f), ui.dpi(20f), ui.dpi(18f))
            addView(View(this@MapActivity).apply { background = GradientDrawable().apply { cornerRadius = ui.dp(3f); setColor(look.dim and 0x00FFFFFF or 0x80000000.toInt()) } },
                LinearLayout.LayoutParams(ui.dpi(40f), ui.dpi(5f)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = ui.dpi(12f) })
            addView(newPlace); addView(myPlaces)
        }
        val sheetParams = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { leftMargin = ui.dpi(12f); rightMargin = ui.dpi(12f); bottomMargin = ui.dpi(12f) }

        // The "me" button sits just above the sheet, bottom right, big enough to hit one-handed.
        locate = ui.icon(R.drawable.ic_locate, 26f, look.onAccent).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(look.accent) }; elevation = ui.dp(6f)
            setPadding(ui.dpi(13f), ui.dpi(13f), ui.dpi(13f), ui.dpi(13f)); contentDescription = "My location"
            setOnClickListener { goToMe() }; ui.pressable(this)
        }
        val locParams = FrameLayout.LayoutParams(ui.dpi(52f), ui.dpi(52f), Gravity.BOTTOM or Gravity.END).apply { rightMargin = ui.dpi(16f) }

        root.addView(searchLayer, searchParams)
        root.addView(topRow, topParams)
        root.addView(locate, locParams)
        root.addView(sheet, sheetParams)
        setContentView(root)
        // The map stops where the sheet starts, so the pin (the map's centre) is never hidden under it.
        sheet.addOnLayoutChangeListener { _, _, t, _, b, _, _, _, _ ->
            val h = b - t + sheetParams.bottomMargin
            if (mapParams.bottomMargin != h - ui.dpi(24f)) { mapParams.bottomMargin = (h - ui.dpi(24f)).coerceAtLeast(0); map.layoutParams = mapParams }
            locParams.bottomMargin = h + ui.dpi(8f); locate.layoutParams = locParams
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            topParams.topMargin = bars.top + ui.dpi(12f)
            searchParams.topMargin = bars.top + ui.dpi(78f)
            sheetParams.bottomMargin = bars.bottom + ui.dpi(12f)
            root.requestLayout(); insets
        }
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    searching -> setSearching(false)
                    myPlaces.visibility == View.VISIBLE -> showMyPlaces(false)
                    else -> { isEnabled = false; onBackPressedDispatcher.onBackPressed() }
                }
            }
        })
        updateCoords()
        loadPlaces(centerOnFirst = true)
    }

    private var restoreEditId = -1L

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong("editing", editing?.id ?: -1L)
    }

    private lateinit var searchBox: EditText
    private var lastSearched: String? = null
    private lateinit var saveBtn: TextView
    private lateinit var cancel: TextView
    private lateinit var searchLayer: ScrollView
    private lateinit var sheet: LinearLayout
    private lateinit var newPlace: LinearLayout
    private lateinit var myPlaces: LinearLayout
    private lateinit var myPlacesLink: TextView
    private lateinit var radiusValue: TextView
    private lateinit var walkText: TextView
    private lateinit var radiusSlider: android.widget.SeekBar
    private lateinit var locate: View
    private var searching = false
    private var savedPlaces: List<Place> = emptyList()

    /** Search mode: the sheet, the pin and the buttons step aside and only your places and results show. */
    private fun setSearching(on: Boolean) {
        if (searching == on) return
        searching = on
        val vis = if (on) View.GONE else View.VISIBLE
        sheet.visibility = vis; locate.visibility = vis; map.visibility = vis
        searchLayer.visibility = if (on) View.VISIBLE else View.GONE
        cancel.visibility = if (on) View.VISIBLE else View.GONE
        if (on) showSearchList(searchBox.text.toString()) else {
            lastSearched = null; searchBox.clearFocus(); searchBox.setText("")
            getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(searchBox.windowToken, 0)
        }
    }

    private fun resultRow(title: String, sub: String, onTap: () -> Unit): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; background = ui.glass(18f)
        setPadding(ui.dpi(16f), ui.dpi(13f), ui.dpi(16f), ui.dpi(13f))
        addView(ui.text(16.5f, 800).apply { text = title; maxLines = 2 })
        if (sub.isNotBlank()) addView(ui.text(13.5f, 500, look.dim).apply { text = sub })
        setOnClickListener { onTap() }; ui.pressable(this)
    }.also { it.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dpi(8f) } }

    private fun showSearchList(q: String) {
        results.removeAllViews()
        val mine = savedPlaces.filter { q.isBlank() || it.label.contains(q.trim(), ignoreCase = true) }
        if (mine.isNotEmpty()) {
            results.addView(ui.text(12f, 800, look.accent).apply { text = "YOUR PLACES"; letterSpacing = 0.14f; setPadding(ui.dpi(4f), ui.dpi(6f), 0, ui.dpi(10f)) })
            mine.forEach { p -> results.addView(resultRow(p.label, "Saved · ${p.radiusM.toInt()} m") { map.moveTo(p.lat, p.lng, 17.0); setSearching(false) }) }
        }
        if (q.trim().length < 2) {
            if (mine.isEmpty()) results.addView(ui.text(15f, 500, look.dim).apply { text = "Type a shop, a street or a town. Your saved places show here."; setPadding(ui.dpi(4f), ui.dpi(8f), 0, 0) })
            return
        }
        results.addView(ui.text(14f, 700, look.dim).apply { text = "Press search on the keyboard to look it up online"; setPadding(ui.dpi(4f), ui.dpi(10f), 0, ui.dpi(6f)) }.also { it.tag = "hint" })
    }

    /** Editing a saved place is visible: the button says Update and the link below becomes Cancel. */
    private fun setEditing(p: Place?) {
        editing = p
        saveBtn.text = if (p != null) "Update ${p.label}" else "Save place"
        if (p != null) myPlacesLink.text = "Cancel editing"
        else myPlacesLink.text = if (savedPlaces.isEmpty()) "No places yet" else "My places (${savedPlaces.size})"
    }

    private fun showMyPlaces(on: Boolean) {
        if (on && editing != null) setEditing(null)
        newPlace.visibility = if (on) View.GONE else View.VISIBLE
        myPlaces.visibility = if (on) View.VISIBLE else View.GONE
        locate.visibility = if (on) View.GONE else View.VISIBLE
    }

    /** Looks the words up (OpenStreetMap's free search; only what you typed is sent) and shows up to six matches to tap. */
    private fun searchPlaces(query: String) {
        val q = query.trim()
        if (q.length < 2) return
        setSearching(true)
        lastSearched = searchBox.text.toString()
        showSearchList(q)
        results.findViewWithTag<View>("hint")?.let { results.removeView(it) }
        val status = ui.text(14.5f, 600, look.dim).apply { text = "Searching…"; setPadding(ui.dpi(4f), ui.dpi(8f), 0, ui.dpi(8f)) }
        results.addView(status)
        Thread {
            val found = runCatching { geocode(q) }.getOrNull()
            runOnUiThread {
                if (!searching) return@runOnUiThread
                results.removeView(status)
                if (found == null) { results.addView(ui.text(15f, 600, look.fg).apply { text = "Couldn't search. Is the internet on? You can still move the map."; setPadding(ui.dpi(4f), ui.dpi(8f), 0, 0) }); return@runOnUiThread }
                if (found.isEmpty()) { results.addView(ui.text(15f, 600, look.fg).apply { text = "Nothing found for \"$q\". Try fewer words or add the city."; setPadding(ui.dpi(4f), ui.dpi(8f), 0, 0) }); return@runOnUiThread }
                results.addView(ui.text(12f, 800, look.accent).apply { text = "RESULTS"; letterSpacing = 0.14f; setPadding(ui.dpi(4f), ui.dpi(10f), 0, ui.dpi(10f)) })
                found.forEach { r ->
                    results.addView(resultRow(r.short, r.label.substringAfter(',', "").trim()) {
                        map.moveTo(r.lat, r.lng, 17.0)
                        if (name.text.isNullOrBlank()) name.setText(r.short)
                        setSearching(false)
                    })
                }
            }
        }.start()
    }

    private data class Found(val label: String, val short: String, val lat: Double, val lng: Double)

    private fun geocode(q: String): List<Found> {
        val url = java.net.URL("https://nominatim.openstreetmap.org/search?format=jsonv2&limit=6&q=" + java.net.URLEncoder.encode(q, "UTF-8"))
        val c = (url.openConnection() as java.net.HttpURLConnection).apply {
            connectTimeout = 8000; readTimeout = 8000; setRequestProperty("User-Agent", "Kataa-Android/1.0 (place search)")
        }
        val arr = org.json.JSONArray(c.inputStream.bufferedReader().use { it.readText() })
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val full = o.optString("display_name")
            Found(full, o.optString("name").ifBlank { full.substringBefore(',') }, o.getDouble("lat"), o.getDouble("lon"))
        }
    }

    private fun updateCoords() {
        val r = map.pinRadiusM.toInt()
        radiusText.text = "Remind me within"
        radiusValue.text = "$r m"
        val min = (r / 80).coerceAtLeast(1)
        walkText.text = "About $min minute${if (min > 1) "s" else ""} on foot. Bigger means an earlier heads up."
        if (::radiusSlider.isInitialized) {
            val p = ((r - MIN_RADIUS) / STEP).coerceIn(0, radiusSlider.max)
            if (radiusSlider.progress != p) radiusSlider.progress = p
        }
    }

    private fun hasLocation() = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun goToMe() {
        if (!hasLocation()) { locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)); return }
        Toast.makeText(this, "Finding you…", Toast.LENGTH_SHORT).show()
        Thread {
            val l = Triggers.currentLocation(this)
            runOnUiThread {
                if (l == null) Toast.makeText(this, "Couldn't find your location. Is GPS on?", Toast.LENGTH_LONG).show()
                else map.moveTo(l.latitude, l.longitude, 17.0)
            }
        }.start()
    }

    private fun savePlace() {
        val label = name.text.toString().trim()
        if (label.isEmpty()) { name.error = "Give it a name"; return }
        val lat = map.centerLat; val lng = map.centerLng; val radius = map.pinRadiusM
        val old = editing
        app.cores.worker.execute {
            val r = runCatching {
                val c = app.cores.core
                if (old != null) c.places.update(old.id, label, lat, lng, radius)
                else c.places.save(label, lat, lng, radiusM = radius)
            }
            runCatching { Triggers.refreshGeofences(this, null, force = true) }
            runOnUiThread {
                if (r.isFailure) { Toast.makeText(this, "Couldn't save: ${r.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show(); return@runOnUiThread }
                setEditing(null)
                Toast.makeText(this, "Saved $label. Say \"remind me to … when I reach $label\".", Toast.LENGTH_LONG).show()
                val retry = intent.getStringExtra(EXTRA_RETRY)
                if (retry != null) { setResult(RESULT_OK, Intent().putExtra(EXTRA_RETRY, retry)); finish(); return@runOnUiThread }
                name.setText("")
                loadPlaces(centerOnFirst = false)
            }
        }
    }

    private fun loadPlaces(centerOnFirst: Boolean) {
        app.cores.worker.execute {
            val places = runCatching { app.cores.core.places.userPlaces().filter { it.origin != PlaceOrigin.POI_PACK } }.getOrDefault(emptyList())
            val last = if (centerOnFirst && places.isEmpty()) Triggers.recentLocation(this, 30 * 60_000L) else null
            runOnUiThread {
                map.markers = places.map { TileMapView.Marker(it.lat, it.lng, it.radiusM, it.label) }
                if (centerOnFirst) when {
                    last != null -> map.moveTo(last.latitude, last.longitude, 16.0)
                    places.isNotEmpty() -> map.moveTo(places.first().lat, places.first().lng, 15.0)
                }
                savedPlaces = places
                if (restoreEditId >= 0) { editing = places.firstOrNull { it.id == restoreEditId }; restoreEditId = -1L }
                setEditing(editing?.let { e -> places.firstOrNull { it.id == e.id } })
                placesBox.removeAllViews()
                if (places.isEmpty()) placesBox.addView(ui.text(15f, 500, look.dim).apply { text = "Nothing saved yet. Tap + Add, move the map and name a place." })
                places.forEach { p ->
                    placesBox.addView(LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = ui.glass(18f)
                        setPadding(ui.dpi(16f), ui.dpi(8f), ui.dpi(6f), ui.dpi(8f))
                        addView(LinearLayout(this@MapActivity).apply {
                            orientation = LinearLayout.VERTICAL
                            addView(ui.text(16.5f, 800).apply { text = p.label })
                            addView(ui.text(13.5f, 500, look.dim).apply { text = "within ${p.radiusM.toInt()} m" })
                            setOnClickListener { showMyPlaces(false); map.moveTo(p.lat, p.lng, 17.0) }
                        }, LinearLayout.LayoutParams(0, -2, 1f))
                        addView(ui.text(14f, 800, look.accent, Gravity.CENTER).apply { text = "Edit"; minimumWidth = ui.dpi(56f); minimumHeight = ui.dpi(44f)
                            setOnClickListener { setEditing(p); name.setText(p.label); map.pinRadiusM = p.radiusM; map.moveTo(p.lat, p.lng, 17.0); showMyPlaces(false)
                                Toast.makeText(this@MapActivity, "Move the map, then Save place", Toast.LENGTH_SHORT).show() } })
                        addView(ui.text(14f, 800, 0xFFFF8A8A.toInt(), Gravity.CENTER).apply { text = "Delete"; minimumWidth = ui.dpi(64f); minimumHeight = ui.dpi(44f)
                            setOnClickListener {
                                android.app.AlertDialog.Builder(this@MapActivity).setTitle("Delete ${p.label}?")
                                    .setMessage("Reminders that wait for this place will stop.")
                                    .setNegativeButton("Keep", null)
                                    .setPositiveButton("Delete") { _, _ ->
                                        if (editing?.id == p.id) setEditing(null)
                                        app.cores.worker.execute { runCatching { app.cores.core.places.delete(p.id) }; runCatching { Triggers.refreshGeofences(this@MapActivity, null, force = true) }; runOnUiThread { loadPlaces(false) } }
                                    }.show()
                            } })
                    }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dpi(8f) })
                }
            }
        }
    }

    companion object {
        private const val MIN_RADIUS = 150
        private const val MAX_RADIUS = 1000
        private const val STEP = 50
        const val EXTRA_NAME = "app.kataa.extra.PLACE_NAME"
        /** What the user said that needed this place; said again after saving so the reminder gets its place. */
        const val EXTRA_RETRY = "app.kataa.extra.RETRY"

        fun intent(context: Context, name: String? = null, retry: String? = null) = Intent(context, MapActivity::class.java)
            .putExtra(EXTRA_NAME, name).putExtra(EXTRA_RETRY, retry)
    }
}

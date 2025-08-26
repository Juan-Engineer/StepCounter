package com.example.stepcounter

import android.Manifest
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity(), SensorEventListener {

    // Variables para los sensores
    private lateinit var sensorManager: SensorManager
    private var accelerometer: Sensor? = null

    // Variables para el conteo de pasos
    private var currentSteps = 0
    private var stepGoal = 5000 // Meta predeterminada

    // Variables para almacenar datos por día
    private val dailySteps = mutableListOf(0, 0, 0, 0, 0, 0, 0) // Pasos por día (Lun-Dom)
    private var currentDayIndex = -1 // Índice del día actual (0=Lunes, 6=Domingo)

    // Constantes para aplicar persistencia
    companion object {
        private const val PREFS_NAME = "StepCounterPrefs"
        private const val KEY_STEP_GOAL = "step_goal"
        private const val KEY_WEEKLY_DATA = "weekly_data"
        private const val DATE_FORMAT = "yyyy-MM-dd"
    }

    // Umbrales para detectar pasos
    private val accelerationThreshold = 10.0f
    private val timeThreshold = 200L // milliseconds
    private var lastStepTime = 0L

    // Views
    private lateinit var txtSteps: EditText
    private lateinit var txtStepsGoal: EditText
    private lateinit var txtTittle: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // Inicializar las vistas
        initializeViews()

        // Solicitar permisos
        checkPermissions()

        // Configurar sensor manager
        setupSensorManager()

        // Configurar listeners
        setupInputListeners()

        // Verificar día y cargar datos
        checkNewDay()
        loadWeeklyData()
        updateTableUI()
    }

    // FUNCIÓN PARA SOLICITAR PERMISOS
    private fun checkPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.ACTIVITY_RECOGNITION
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                // Solicitar el permiso
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.ACTIVITY_RECOGNITION),
                    1001
                )
            } else {
                // Permiso ya concedido
                setupSensorManager()
            }
        } else {
            // Para versiones anteriores a Android 10, no se necesita permiso explícito
            setupSensorManager()
        }
    }

    // MANEJAR RESULTADO DE PERMISOS
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)

        if (requestCode == 1001) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "Permiso concedido", Toast.LENGTH_SHORT).show()
                setupSensorManager()
            } else {
                Toast.makeText(this, "El conteo de pasos puede no funcionar correctamente", Toast.LENGTH_LONG).show()
                // Puedes desactivar funciones o mostrar un mensaje al usuario
            }
        }
    }

    private fun initializeViews() {
        txtSteps = findViewById(R.id.txt_steps)
        txtStepsGoal = findViewById(R.id.txt_steps_goal)
        txtTittle = findViewById(R.id.txt_tittle)

        // Cargar meta guardada o usar 5000 por defecto
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        stepGoal = prefs.getInt(KEY_STEP_GOAL, 5000)

        txtSteps.setText(currentSteps.toString())
        txtStepsGoal.setText(stepGoal.toString()) // Mostrar la meta (guardada o 5000)
        txtSteps.isEnabled = false
    }

    private fun setupSensorManager() {
        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager

        // Verificar si el dispositivo tiene acelerómetro
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        if (accelerometer == null) {
            Toast.makeText(this, "Este dispositivo no tiene acelerómetro", Toast.LENGTH_LONG).show()
        } else {
            // Solo registrar el listener si tenemos los permisos
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
                ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.ACTIVITY_RECOGNITION
                ) == PackageManager.PERMISSION_GRANTED) {

                sensorManager.registerListener(
                    this,
                    accelerometer,
                    SensorManager.SENSOR_DELAY_NORMAL
                )
            }
        }
    }

    private fun setupInputListeners() {
        // Cuando pierde el foco (al tocar fuera del campo)
        txtStepsGoal.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                updateStepGoal()
            }
        }

        // Cuando presiona Enter en el teclado
        txtStepsGoal.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                updateStepGoal()
                // Ocultar teclado
                val imm = getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
                imm.hideSoftInputFromWindow(txtStepsGoal.windowToken, 0)
                true
            } else {
                false
            }
        }
    }

    private fun updateStepGoal() {
        try {
            val newGoal = txtStepsGoal.text.toString().toInt()
            if (newGoal > 0) {
                stepGoal = newGoal

                // Guardar la meta persistentemente
                val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                prefs.edit().putInt(KEY_STEP_GOAL, stepGoal).apply()

                Toast.makeText(this, "Meta establecida: $stepGoal pasos", Toast.LENGTH_SHORT).show()
                updateStepDisplay()
            } else {
                Toast.makeText(this, "La meta debe ser mayor a 0", Toast.LENGTH_SHORT).show()
                txtStepsGoal.setText(stepGoal.toString())
            }
        } catch (e: NumberFormatException) {
            Toast.makeText(this, "Ingresa un número válido", Toast.LENGTH_SHORT).show()
            txtStepsGoal.setText(stepGoal.toString())
        }
    }

    private fun setupGoalInput() {
        // Limitar el input a solo números
        txtStepsGoal.inputType = android.text.InputType.TYPE_CLASS_NUMBER

        // Agregar un TextWatcher para validación en tiempo real
        txtStepsGoal.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}

            override fun afterTextChanged(s: android.text.Editable?) {
                // Validar que no sea demasiado grande
                if (s?.length ?: 0 > 6) { // Máximo 999,999 pasos
                    txtStepsGoal.error = "Máximo 999,999 pasos"
                } else {
                    txtStepsGoal.error = null
                }
            }
        })
    }

    override fun onResume() {
        super.onResume()
        // Solo registrar el listener si tenemos permisos
        if (accelerometer != null &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
                    ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.ACTIVITY_RECOGNITION
                    ) == PackageManager.PERMISSION_GRANTED)) {

            sensorManager.registerListener(
                this,
                accelerometer,
                SensorManager.SENSOR_DELAY_NORMAL
            )
        }
    }

    override fun onPause() {
        super.onPause()
        // Desregistrar el listener para ahorrar batería
        sensorManager.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        event?.let {
            if (it.sensor.type == Sensor.TYPE_ACCELEROMETER) {
                detectStep(it)
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // No necesitamos hacer nada aquí generalmente
    }

    private fun detectStep(event: SensorEvent) {
        val currentTime = System.currentTimeMillis()

        // Obtener valores del acelerómetro en los 3 ejes
        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]

        // Calcular la aceleración total (magnitud del vector)
        val acceleration = Math.sqrt(
            (x * x + y * y + z * z).toDouble()
        ).toFloat()

        // Verificar si es un paso
        if (acceleration > accelerationThreshold &&
            (currentTime - lastStepTime) > timeThreshold) {

            lastStepTime = currentTime
            currentSteps++

            // Actualizar la UI en el hilo principal
            runOnUiThread {
                updateStepDisplay()
            }
        }
    }

    private fun updateStepDisplay() {
        txtSteps.setText(currentSteps.toString())

        // Guardar los pasos en el día actual
        if (currentDayIndex != -1) {
            dailySteps[currentDayIndex] = currentSteps
            saveWeeklyData()
        }

        // Verificar si se alcanzó la meta
        val progress = currentSteps.toFloat() / stepGoal.toFloat()

        if (progress >= 1.0f) {
            txtStepsGoal.setTextColor(getColor(android.R.color.holo_green_dark))
            txtTittle.text = "¡Meta Alcanzada! 🎉"
            txtTittle.setTextColor(getColor(android.R.color.holo_green_dark))
        } else if (progress >= 0.75f) {
            txtStepsGoal.setTextColor(getColor(android.R.color.holo_orange_dark))
            txtTittle.text = "¡Casi lo logras! 🔥"
            txtTittle.setTextColor(getColor(android.R.color.holo_orange_dark))
        } else {
            txtStepsGoal.setTextColor(getColor(android.R.color.black))
            txtTittle.text = "Healthy StepCounter"
            txtTittle.setTextColor(getColor(android.R.color.black))
        }

        val percentage = (progress * 100).toInt()
        txtSteps.hint = "$percentage% completado"
    }

    private fun getCurrentDayIndex(): Int {
        val calendar = Calendar.getInstance()
        val dayOfWeek = calendar.get(Calendar.DAY_OF_WEEK)

        // Convertir de Calendar (Domingo=1, Lunes=2) a nuestro formato (Lunes=0, Domingo=6)
        return when (dayOfWeek) {
            Calendar.MONDAY -> 0
            Calendar.TUESDAY -> 1
            Calendar.WEDNESDAY -> 2
            Calendar.THURSDAY -> 3
            Calendar.FRIDAY -> 4
            Calendar.SATURDAY -> 5
            Calendar.SUNDAY -> 6
            else -> 0
        }
    }

    private fun checkNewDay() {
        val todayIndex = getCurrentDayIndex()
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val lastSavedDay = prefs.getInt("last_saved_day", -1)
        val lastSavedDate = prefs.getString("last_saved_date", "")

        val currentDate = SimpleDateFormat(DATE_FORMAT, Locale.getDefault()).format(Date())

        if (lastSavedDay != todayIndex || lastSavedDate != currentDate) {
            // ¡Es un nuevo día!
            if (lastSavedDate != currentDate) {
                // Nuevo día natural, reiniciar contador
                currentSteps = 0
                txtSteps.setText("0")
            }

            currentDayIndex = todayIndex

            // Guardar el día y fecha actual
            prefs.edit()
                .putInt("last_saved_day", todayIndex)
                .putString("last_saved_date", currentDate)
                .apply()
        }
    }

    private fun saveWeeklyData() {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val json = JSONArray(dailySteps).toString()
        prefs.edit().putString(KEY_WEEKLY_DATA, json).apply()
    }

    private fun loadWeeklyData() {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val json = prefs.getString(KEY_WEEKLY_DATA, null)

        if (json != null) {
            try {
                val jsonArray = JSONArray(json)
                for (i in 0 until minOf(jsonArray.length(), 7)) {
                    dailySteps[i] = jsonArray.getInt(i)
                }
            } catch (e: Exception) {
                // Si hay error, inicializar con ceros
                dailySteps.fill(0)
            }
        }

        // Cargar pasos del día actual
        if (currentDayIndex != -1) {
            currentSteps = dailySteps[currentDayIndex]
        }
    }

    private fun updateTableUI() {
        try {
            val dayViews = listOf(
                findViewById<TextView?>(R.id.tvDay1),
                findViewById<TextView?>(R.id.tvDay2),
                findViewById<TextView?>(R.id.tvDay3),
                findViewById<TextView?>(R.id.tvDay4),
                findViewById<TextView?>(R.id.tvDay5),
                findViewById<TextView?>(R.id.tvDay6),
                findViewById<TextView?>(R.id.tvDay7)
            )

            val stepsViews = listOf(
                findViewById<TextView?>(R.id.tvSteps1),
                findViewById<TextView?>(R.id.tvSteps2),
                findViewById<TextView?>(R.id.tvSteps3),
                findViewById<TextView?>(R.id.tvSteps4),
                findViewById<TextView?>(R.id.tvSteps5),
                findViewById<TextView?>(R.id.tvSteps6),
                findViewById<TextView?>(R.id.tvSteps7)
            )

            val goalViews = listOf(
                findViewById<TextView?>(R.id.tvGoal1),
                findViewById<TextView?>(R.id.tvGoal2),
                findViewById<TextView?>(R.id.tvGoal3),
                findViewById<TextView?>(R.id.tvGoal4),
                findViewById<TextView?>(R.id.tvGoal5),
                findViewById<TextView?>(R.id.tvGoal6),
                findViewById<TextView?>(R.id.tvGoal7)
            )

            // Nombres de los días SIN estrellas
            val dayNames = listOf("Lun", "Mar", "Mié", "Jue", "Vie", "Sáb", "Dom")

            // Actualizar solo las vistas que existen
            for (i in 0 until 7) {
                // ⭐ SOLO mostrar estrella en el día actual (sin añadir múltiples)
                val dayText = if (i == currentDayIndex) {
                    "${dayNames[i]} ⭐" // Una sola estrella
                } else {
                    dayNames[i]
                }

                dayViews.getOrNull(i)?.text = dayText
                stepsViews.getOrNull(i)?.text = dailySteps[i].toString()

                // Colores según si alcanzó la meta
                if (dailySteps[i] >= stepGoal) {
                    goalViews.getOrNull(i)?.text = "✅"
                    goalViews.getOrNull(i)?.setTextColor(getColor(android.R.color.holo_green_dark))
                    stepsViews.getOrNull(i)?.setTextColor(getColor(android.R.color.holo_green_dark))
                } else {
                    goalViews.getOrNull(i)?.text = "❌"
                    goalViews.getOrNull(i)?.setTextColor(getColor(android.R.color.holo_red_dark))
                    stepsViews.getOrNull(i)?.setTextColor(getColor(android.R.color.holo_blue_dark))
                }

                // ⭐ Color especial solo para el día actual
                if (i == currentDayIndex) {
                    dayViews.getOrNull(i)?.setTextColor(getColor(android.R.color.holo_orange_dark))
                } else {
                    dayViews.getOrNull(i)?.setTextColor(getColor(android.R.color.black))
                }
            }
        } catch (e: Exception) {
            Log.e("MainActivity", "Error updating table: ${e.message}")
        }
    }

    // Función para reiniciar el contador
    fun resetCounter() {
        currentSteps = 0
        updateStepDisplay()
        Toast.makeText(this, "Contador reiniciado", Toast.LENGTH_SHORT).show()
    }
}
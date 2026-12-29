
package com.yannick.antenne

import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class SettingsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        val prefs = getSharedPreferences("antenne", MODE_PRIVATE)
        val input = findViewById<EditText>(R.id.keyInput)
        input.setText(prefs.getString("cle", ""))

        findViewById<Button>(R.id.btnSave).setOnClickListener {
            prefs.edit().putString("cle", input.text.toString().trim()).apply()
            Toast.makeText(this, "Clé enregistrée", Toast.LENGTH_SHORT).show()
            finish()
        }
    }
}

package edu.iu.luddy.capstoneproject

import android.os.Bundle
import android.widget.Button
import androidx.appcompat.app.AppCompatActivity

class AboutActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.about_activity)

        val backButton: Button = findViewById(R.id.button_back_home)
        backButton.setOnClickListener {
            // Just close this screen and return to MainActivity
            finish()
        }
    }
}

package com.example

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import com.example.notifications.TreasuryAlertsScheduler
import com.example.ui.AppContent
import com.example.ui.theme.OistarsXrTheme

class MainActivity : FragmentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    TreasuryAlertsScheduler.schedulePeriodic(applicationContext)
    enableEdgeToEdge()
    setContent {
      OistarsXrTheme {
        AppContent()
      }
    }
  }
}

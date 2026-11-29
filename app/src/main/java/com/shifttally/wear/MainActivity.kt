package com.shifttally.wear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.shifttally.wear.data.Store
import com.shifttally.wear.ui.ShiftTallyApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        setContent { ShiftTallyApp() }
    }
}

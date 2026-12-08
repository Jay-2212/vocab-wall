package com.jaybharti.vocabwall.ui.onboarding

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jaybharti.vocabwall.appGraph
import com.jaybharti.vocabwall.ui.ConnectionForm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class OnboardingViewModel(application: Application) : AndroidViewModel(application) {
    private val graph = application.appGraph

    val connection = ConnectionForm(graph, viewModelScope, application.applicationContext)

    /** Saves typed credentials (if any). Calls [onSaved] only when the fields are blank or valid. */
    fun saveConnection(onSaved: () -> Unit) {
        viewModelScope.launch {
            if (connection.saveIfValid()) onSaved()
        }
    }

    /** Saves credentials if valid, marks onboarding done, then calls [onFinished]. */
    fun finish(onFinished: () -> Unit) {
        viewModelScope.launch {
            // An invalid half-typed connection should not trap the user in onboarding; Settings can fix it later.
            connection.saveIfValid()
            withContext(Dispatchers.IO) { graph.settings.setOnboardingDone(true) }
            onFinished()
        }
    }
}

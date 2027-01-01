package io.github.hazymorning.ginko.ui.settings

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.sources.ReceivedValue
import io.github.hazymorning.ginko.sources.ReceivedValues
import io.github.hazymorning.ginko.ui.common.whileShown
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class ValuesViewModel(application: Application) : ViewModel() {
    private val graph = application.graph

    /** Null until it is known. */
    val received: StateFlow<ReceivedValues?> = graph.receivedValues.values.whileShown(viewModelScope, null)

    fun turnOn() {
        graph.scope.launch { graph.receivedValues.turnOn() }
    }

    fun turnOff() = change { graph.receivedValues.turnOff() }

    fun delete(names: Set<String>) = change { graph.receivedValues.delete(names) }

    fun restore(deleted: Map<String, ReceivedValue>) = change { graph.receivedValues.restore(deleted) }

    /** The widgets follow the names that [change] returns. */
    private fun change(change: suspend () -> Set<String>) {
        graph.scope.launch { graph.valuesChanged(change()) }
    }

    companion object {
        val Factory = viewModelFactory { initializer { ValuesViewModel(checkNotNull(this[APPLICATION_KEY])) } }
    }
}

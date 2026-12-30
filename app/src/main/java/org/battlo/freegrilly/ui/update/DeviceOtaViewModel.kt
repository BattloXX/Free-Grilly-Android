package org.battlo.freegrilly.ui.update

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import org.battlo.freegrilly.data.GrillyRepository
import org.battlo.freegrilly.data.update.FirmwareUpdateCoordinator
import javax.inject.Inject

@HiltViewModel
class DeviceOtaViewModel @Inject constructor(
    val updates: FirmwareUpdateCoordinator,
    repository: GrillyRepository,
) : ViewModel() {
    val state = updates.state.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val available = updates.available.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val busy = updates.busy.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val supportsOta = combine(repository.features, repository.isDemo) { features, demo -> features.ota && !demo }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
}

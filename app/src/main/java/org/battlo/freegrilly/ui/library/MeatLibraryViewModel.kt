package org.battlo.freegrilly.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.DeviceStore
import org.battlo.freegrilly.ui.UserMessages
import org.battlo.freegrilly.data.GrillyRepository
import org.battlo.freegrilly.data.device.model.ProbePatch
import org.battlo.freegrilly.data.food.FoodItem
import org.battlo.freegrilly.data.food.FoodRepository
import javax.inject.Inject

@HiltViewModel
class MeatLibraryViewModel @Inject constructor(
    private val foodRepository: FoodRepository,
    private val grillyRepository: GrillyRepository,
    deviceStore: DeviceStore,
    private val userMessages: UserMessages,
) : ViewModel() {

    val unit: StateFlow<String> = deviceStore.temperatureUnit
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "celcius")

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedCategory = MutableStateFlow<String?>(null)
    val selectedCategory: StateFlow<String?> = _selectedCategory.asStateFlow()

    private val _categories = MutableStateFlow<List<String>>(emptyList())
    val categories: StateFlow<List<String>> = _categories.asStateFlow()

    val filteredFoods: StateFlow<List<FoodItem>> = combine(_searchQuery, _selectedCategory) { q, cat ->
        Pair(q, cat)
    }.map { (q, cat) ->
        when {
            q.isNotBlank() -> foodRepository.searchFoods(q)
            cat != null -> foodRepository.getFoodsByCategory(cat)
            else -> foodRepository.bundledFoods
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        viewModelScope.launch {
            foodRepository.loadBundledFoods()
            _categories.value = foodRepository.getCategories()
        }
    }

    fun setSearchQuery(q: String) { _searchQuery.value = q }
    fun setCategory(cat: String?) { _selectedCategory.value = cat }

    private val _assigning = MutableStateFlow(false)
    val assigning = _assigning.asStateFlow()

    /**
     * Names the probe after the food and sets a target alarm with a zero minimum.
     * The doneness minimum is a serving suggestion. Probe type and calibration are preserved.
     */
    fun assignToProbe(probeId: Int, food: FoodItem, targetC: Int, onSuccess: () -> Unit) {
        if (_assigning.value) return
        _assigning.value = true
        viewModelScope.launch {
            val result = try {
                grillyRepository.patchProbe(ProbePatch(probeId, food.nameDe, targetC.toFloat(), 0f))
            } finally {
                _assigning.value = false
            }
            if (result.isSuccess) onSuccess() else userMessages.show(R.string.error_assign_food)
        }
    }
}

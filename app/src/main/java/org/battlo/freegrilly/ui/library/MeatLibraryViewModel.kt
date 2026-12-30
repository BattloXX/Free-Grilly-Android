package org.battlo.freegrilly.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.DeviceStore
import org.battlo.freegrilly.data.GrillyRepository
import org.battlo.freegrilly.data.device.model.ProbePatch
import org.battlo.freegrilly.data.food.FoodEntity
import org.battlo.freegrilly.data.food.FoodItem
import org.battlo.freegrilly.data.food.FoodRepository
import org.battlo.freegrilly.data.food.FoodTemperatures
import org.battlo.freegrilly.data.food.LibraryFood
import org.battlo.freegrilly.ui.UserMessages
import javax.inject.Inject

internal data class LibrarySources(
    val bundled: List<FoodItem>,
    val custom: List<FoodEntity>,
    val favoriteIds: Set<String>,
)

@HiltViewModel
class MeatLibraryViewModel @Inject constructor(
    private val foodRepository: FoodRepository,
    private val grillyRepository: GrillyRepository,
    deviceStore: DeviceStore,
    private val userMessages: UserMessages,
) : ViewModel() {

    val unit = deviceStore.temperatureUnit
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _loadFailed = MutableStateFlow(false)
    val loadFailed = _loadFailed.asStateFlow()
    private val _assigning = MutableStateFlow(false)
    val assigning = _assigning.asStateFlow()

    internal val foods = combine(
        foodRepository.bundledFoods, foodRepository.customFoods, foodRepository.bundledFavoriteIds,
    ) { bundled, custom, favoriteIds ->
        bundled?.let { LibrarySources(it, custom, favoriteIds.toSet()) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        loadFoods()
    }

    fun loadFoods() = viewModelScope.launch {
        _loadFailed.value = false
        try {
            foodRepository.loadBundledFoods()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            _loadFailed.value = true
        }
    }

    suspend fun saveFood(food: FoodEntity?, name: String, appLanguage: String, temperatures: FoodTemperatures) =
        commit(R.string.error_save_food) { foodRepository.saveCustomFood(food, name, appLanguage, temperatures) }

    suspend fun deleteFood(id: String) =
        commit(R.string.error_delete_food) { foodRepository.deleteCustomFood(id) }

    internal fun setFavorite(food: LibraryFood) = viewModelScope.launch {
        commit(R.string.error_save_food) {
            foodRepository.setFavorite(food.id, custom = food.custom != null, favorite = !food.favorite)
        }
    }

    /**
     * The doneness minimum is a serving suggestion. Keep the assigned alarm in target mode.
     */
    fun assignToProbe(probeId: Int, name: String, targetC: Float, onSuccess: () -> Unit) {
        if (_assigning.value) return
        _assigning.value = true
        viewModelScope.launch {
            val result = try {
                grillyRepository.patchProbe(ProbePatch(probeId, name, targetC, 0f))
            } finally {
                _assigning.value = false
            }
            if (result.isSuccess) onSuccess() else userMessages.show(R.string.error_assign_food)
        }
    }

    private suspend fun commit(errorMessage: Int, action: suspend () -> Unit): Boolean {
        return try {
            action()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            userMessages.show(errorMessage)
            false
        }
    }
}

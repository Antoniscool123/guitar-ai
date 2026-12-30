package com.aiguitarcoach.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Reaktiv adgang til Amp & Tone-data (gear-profil, pedaler, tone-presets)
 * oven på [LocalDatabase]. Følger samme mønster som [ExerciseRepository]:
 * StateFlow-spejle opdateres efter hver skrivning på IO-dispatcheren.
 */
class AmpToneRepository(private val database: LocalDatabase) {

    private val _gear = MutableStateFlow(GearProfile())
    val gearFlow: StateFlow<GearProfile> = _gear.asStateFlow()

    private val _presets = MutableStateFlow<List<TonePreset>>(emptyList())
    val presetsFlow: StateFlow<List<TonePreset>> = _presets.asStateFlow()

    suspend fun load() = withContext(Dispatchers.IO) {
        _gear.value = database.loadGearProfile()
        _presets.value = database.loadTonePresets()
    }

    suspend fun saveGear(profile: GearProfile) = withContext(Dispatchers.IO) {
        database.saveGearProfile(profile)
        _gear.value = database.loadGearProfile()
    }

    suspend fun addPedal(pedal: PedalItem) = withContext(Dispatchers.IO) {
        database.insertPedal(pedal.copy(sortOrder = _gear.value.pedals.size))
        _gear.value = database.loadGearProfile()
    }

    suspend fun updatePedal(pedal: PedalItem) = withContext(Dispatchers.IO) {
        database.updatePedal(pedal)
        _gear.value = database.loadGearProfile()
    }

    suspend fun deletePedal(id: Long) = withContext(Dispatchers.IO) {
        database.deletePedal(id)
        _gear.value = database.loadGearProfile()
    }

    /** Gemmer et nyt preset og returnerer dets id. */
    suspend fun savePreset(preset: TonePreset): Long = withContext(Dispatchers.IO) {
        val id = database.insertTonePreset(preset)
        _presets.value = database.loadTonePresets()
        id
    }

    suspend fun updatePreset(preset: TonePreset) = withContext(Dispatchers.IO) {
        database.updateTonePreset(preset)
        _presets.value = database.loadTonePresets()
    }

    suspend fun deletePreset(id: Long) = withContext(Dispatchers.IO) {
        database.deleteTonePreset(id)
        _presets.value = database.loadTonePresets()
    }
}

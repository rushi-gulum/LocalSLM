package com.localslm.data

import org.junit.Assert.*
import org.junit.Test

class DeviceCompatibilityTest {
    private val mib = 1024L * 1024
    private fun device(freeMb: Long, storageMb: Long = 8192, bits64: Boolean = true) =
        DeviceProfile(4096 * mib, freeMb * mib, storageMb * mib, bits64, emptyList())

    @Test fun smallModelCanFitLowerMemoryAnd32BitDevices() {
        val model = PredefinedModels.getModelById("qwen2.5-0.5b-instruct")!!
        val fit = DeviceCompatibility.assess(device(1024, bits64 = false), model.sizeBytes, 2048, model.kvBytesPerToken)
        assertTrue(fit.canRun); assertTrue(fit.canDownload)
        assertEquals(491400032L + 256 * mib + 24 * mib, fit.estimatedWorkingSetBytes)
    }
    @Test fun contextAndArchitectureChangeMemoryRequirements() {
        val model = PredefinedModels.getModelById("phi-3.5-mini")!!
        val short = DeviceCompatibility.assess(device(4096), model.sizeBytes, 512, model.kvBytesPerToken)
        val long = DeviceCompatibility.assess(device(4096), model.sizeBytes, 2048, model.kvBytesPerToken)
        assertTrue(short.canRun); assertFalse(long.canRun)
        assertEquals(576 * mib, long.estimatedWorkingSetBytes - short.estimatedWorkingSetBytes)
    }
    @Test fun physicalRamDoesNotRemove32BitAddressSpaceLimits() {
        val fit = DeviceCompatibility.assess(device(16384, bits64 = false), 2048 * mib, 512, 12288)
        assertFalse(fit.addressSpaceFits); assertFalse(fit.canRun); assertFalse(fit.canDownload)
        assertTrue(DeviceCompatibility.loadProblem(fit, 16384 * mib)!!.contains("32-bit"))
    }
    @Test fun downloadAvailabilitySeparatesTemporaryRamPressureFromStorage() {
        val weights = 500 * mib
        val lowRam = DeviceCompatibility.assess(device(256), weights, 2048, 12288)
        assertFalse(lowRam.canRun); assertTrue(lowRam.canDownload)
        val lowStorage = DeviceCompatibility.assess(device(4096, 500), weights, 2048, 12288)
        assertTrue(lowStorage.canRun); assertFalse(lowStorage.canDownload)
        assertEquals(566 * mib, lowStorage.requiredStorageBytes)
    }
    @Test fun equalityBoundariesAndInvalidSizesAreHandled() {
        val initial = DeviceCompatibility.assess(device(4096), 500 * mib, 512, 12288)
        val exact = DeviceProfile(4096 * mib, initial.minimumAvailableRamBytes, initial.requiredStorageBytes, true, emptyList())
        assertTrue(DeviceCompatibility.assess(exact, 500 * mib, 512, 12288).canRun)
        assertFalse(DeviceCompatibility.assess(exact.copy(availableRamBytes = exact.availableRamBytes - 1), 500 * mib, 512, 12288).canRun)
        assertThrows(IllegalArgumentException::class.java) { DeviceCompatibility.assess(exact, -1, 512) }
        assertThrows(IllegalArgumentException::class.java) { DeviceCompatibility.assess(exact, Long.MAX_VALUE, 512) }
    }
}

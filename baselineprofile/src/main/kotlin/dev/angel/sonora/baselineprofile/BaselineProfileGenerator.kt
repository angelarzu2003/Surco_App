package dev.angel.sonora.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Recorre la app como un usuario y guarda qué clases y métodos usó: el sistema los precompila al instalar. */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generate() = rule.collect(packageName = PACKAGE, includeInStartupProfile = true) {
        grantPermissions()
        pressHome()
        startActivityAndWait()
        dismissFirstRun()
        browse()
        openSubscreens()
        playAndResume()
    }
}

package dev.angel.sonora.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import dev.angel.sonora.core.ui.season.SeasonalSnow
import dev.angel.sonora.core.ui.season.rememberSeasonalSnow
import dev.angel.sonora.core.ui.season.snowCanFall
import java.time.LocalDate

/** "Nieve de temporada": solo está mientras puede nevar; el 2 de enero de 2027 se va sola. */
@Composable
internal fun SeasonalSnowSetting() {
    val season = remember { SeasonalSnow.isSeason(LocalDate.now()) }
    if (!season || !snowCanFall()) return
    val snow = rememberSeasonalSnow()
    SwitchRow(
        title = stringResource(R.string.settings_snow),
        description = stringResource(R.string.settings_snow_desc),
        checked = snow.wanted,
        onChange = snow::set,
    )
}

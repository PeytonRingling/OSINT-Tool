package vip.ringling.recon.ui.radar

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import vip.ringling.recon.domain.AddressQuery
import vip.ringling.recon.ui.signal.FormBody
import vip.ringling.recon.ui.signal.FormDialog
import vip.ringling.recon.ui.signal.SegmentedControl
import vip.ringling.recon.ui.signal.SignalLabel
import vip.ringling.recon.ui.signal.SignalTextField
import vip.ringling.recon.ui.theme.ReconTheme

/** Offender-registry search around a street address (Idaho's own "map search"): street, city and radius, plus the legal notice, before anything is sent. */
@Composable
fun AddressSearchDialog(onSearch: (AddressQuery) -> Unit, onDismiss: () -> Unit) = FormDialog(onDismiss) { AddressSearchForm(onSearch, onDismiss) }

@Composable
fun AddressSearchForm(onSearch: (AddressQuery) -> Unit, onDismiss: () -> Unit, initialStreet: String = "", initialCity: String = "") {
    var street by rememberSaveable { mutableStateOf(initialStreet) }
    var city by rememberSaveable { mutableStateOf(initialCity) }
    var radiusIndex by rememberSaveable { mutableIntStateOf(1) }
    val miles = AddressQuery.CHOICES[radiusIndex]
    val query = AddressQuery.of(street, city, miles)
    FormBody("Registry near an address", "Search", query != null, { query?.let(onSearch) }, onDismiss) {
        SignalTextField(street, { street = it }, "Street, e.g. 700 W Jefferson St", description = "Street address")
        SignalTextField(city, { city = it }, "Idaho city, e.g. Boise", description = "Idaho city", onGo = { query?.let(onSearch) })
        SignalLabel("How far")
        SegmentedControl(AddressQuery.CHOICES.map { if (it == AddressQuery.CITY_WIDE) "City" else "$it mi" }, radiusIndex, { radiusIndex = it })
        Text(
            if (miles == AddressQuery.CITY_WIDE) "Everyone the Idaho State Police registry has in that city, nearest first. Up to 400 are placed on the map." else "Registered addresses within $miles ${if (miles == 1) "mile" else "miles"}, nearest first, from the Idaho State Police registry.",
            color = ReconTheme.signal.muted, style = MaterialTheme.typography.bodySmall,
        )
        Rules("Idaho Code 74-120: this information may not be used for any commercial purpose or to compile a telephone or mailing list, and must not be used to harass, threaten or harm anyone. Shown live, not saved.")
    }
}

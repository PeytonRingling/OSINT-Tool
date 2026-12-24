package vip.ringling.recon.data

import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import vip.ringling.recon.domain.AccountChoice
import vip.ringling.recon.domain.ExposureProfile
import vip.ringling.recon.domain.ExposureProfiles
import vip.ringling.recon.domain.ScanInput
import vip.ringling.recon.domain.ScanRecord
import vip.ringling.recon.domain.TwoStep
import vip.ringling.recon.domain.TwoStepChoice
import vip.ringling.recon.domain.TwoStepPlan

/** Saved scans plus what Clean up says about them: targets that aren't the user's are left out, and so are accounts they closed. */
class KnownData @Inject constructor(history: HistoryRepository, cleanup: CleanupRepository) {
    class Source(private val records: List<ScanRecord>, private val view: CleanupView) {
        fun profile(only: ScanInput? = null): ExposureProfile = ExposureProfiles.build(
            records, only, view.hiddenTargets, closed,
        )
        fun twoStep(choices: Map<String, TwoStepChoice>): TwoStepPlan = TwoStep.plan(records, view.hiddenTargets, closed) { choices[it] }

        private val closed get() = view.groups.flatMap { g -> g.accounts.filter { it.mark?.choice == AccountChoice.CLOSED }.map { g.target to it.site } }.toSet()
    }

    val source: Flow<Source> = combine(history.records, cleanup.view, ::Source)
}

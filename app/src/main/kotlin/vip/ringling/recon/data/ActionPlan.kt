package vip.ringling.recon.data

import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import vip.ringling.recon.domain.Checkup
import vip.ringling.recon.domain.CheckupBuilder

/** The fixes across every saved scan, shared by Home, the Log and the plan screen so they always agree. Null when nothing has been scanned. */
class ActionPlan @Inject constructor(history: HistoryRepository, handled: HandledRepository) {
    val checkup: Flow<Checkup?> = combine(history.records, handled.handled) { records, done ->
        CheckupBuilder.build(records) { HandledRepository.keyOf(it.input, it.finding) in done }
    }.flowOn(Dispatchers.Default)
}

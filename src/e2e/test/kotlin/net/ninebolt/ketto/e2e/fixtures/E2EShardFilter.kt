package net.ninebolt.ketto.e2e.fixtures

import org.junit.platform.engine.FilterResult
import org.junit.platform.engine.TestDescriptor
import org.junit.platform.engine.UniqueId
import org.junit.platform.launcher.PostDiscoveryFilter

class E2EShardFilter : PostDiscoveryFilter {
    private val index = System.getProperty("ketto.e2e.shard.index")?.toInt()
    private val count = System.getProperty("ketto.e2e.shard.count")?.toInt()
    private var excluded = emptySet<UniqueId>()

    init {
        require((index == null && count == null) || (index != null && count != null && index in 0 until count)) {
            "E2E sharding requires both index and count, with 0 <= index < count"
        }
    }

    override fun apply(descriptor: TestDescriptor): FilterResult {
        if (index == null || count == null) return FilterResult.included(null)
        if (descriptor.isRoot) {
            excluded = descriptor.children
                .asSequence()
                .flatMap { it.shardCandidates() }
                .map { it.uniqueId }
                .sortedBy(UniqueId::toString)
                .filterIndexed { position, _ -> position % count != index }
                .toSet()
        }
        return FilterResult.includedIf(descriptor.uniqueId !in excluded)
    }

    private fun TestDescriptor.shardCandidates(): Sequence<TestDescriptor> = if (isTest || mayRegisterTests()) {
        sequenceOf(this)
    } else {
        children.asSequence().flatMap { it.shardCandidates() }
    }
}

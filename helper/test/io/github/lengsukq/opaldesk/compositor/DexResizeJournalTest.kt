package io.github.lengsukq.opaldesk.compositor

import android.os.Binder
import io.github.lengsukq.opaldesk.DesktopRenderGrant
import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import io.github.lengsukq.opaldesk.protocol.WindowRect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Test

class DexResizeJournalTest {
    private val journal = DexResizeJournal()
    private val grant = DesktopRenderGrant(Binder(), Binder(), 4, -1)
    private val binding = WorkspaceBinding(grant, 2, 7, "local", true, 1920, 1080)
    private val session = DexResizeJournal.Session(binding, 12)
    private val initial = CompositorWindow(1, "p", ".A", "a", "LIVE", "FLOATING", WindowRect(80,80,880,680),
        800,560,160,3,148,1,true,0,false,displayUniqueId="VD3",canvasFrame=false,multitaskFrame=false,
        ownedDesktopResize=true,canvasResizeAllowed=true)
    private val before = requireNotNull(DexSizeSample.from(initial))
    private val after = before.copy(frame=WindowRect(80,80,980,780),width=900,height=660)
    private val ack = requireNotNull(DexSizeReceipt.confirmed(before,after.frame,after,true))
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private fun sync(w: List<CompositorWindow>, profile: Set<Int> = emptySet(), epoch: DexResizeJournal.Session? = session) {
        journal.sync(epoch, DexResizeJournal.visibleOwners(w,profile))
    }
    private fun host(epoch: DexResizeJournal.Session = session) = DexResizeHost(journal, epoch, scope)

    @Test fun rebuildingCaptionAndTemporarySurfaceLossDoNotLoseVerifiedReceiptOrQueue() {
        sync(listOf(initial))
        val old = requireNotNull(host().entry(before.owner))
        old.receipt = ack
        sync(listOf(initial.copy(focused=false,taskVerified=false,surfaceGeneration=6)))
        assertNull(DexSizeSample.from(initial.copy(taskVerified=false)))
        sync(listOf(initial.copy(frame=after.frame,contentWidth=after.width,contentHeight=after.height,surfaceGeneration=7)))
        val rebuilt = requireNotNull(host().entry(before.owner))
        assertSame(old.queue, rebuilt.queue)
        assertEquals(before.frame, rebuilt.receipt?.restore(after, WindowRect(0,0,1920,1080)))
        rebuilt.receipt = null
        assertNull(old.receipt)
    }

    @Test fun modeBindingsEngineSlotOrRendererChangeNeverReuseReceipts() {
        for (other in listOf(session.copy(modeRevision=13), session.copy(binding=binding.copy(slot=3)),
            session.copy(binding=binding.copy(revision=8)), session.copy(binding=binding.copy(target="external")),
            session.copy(binding=binding.copy(grant=grant.copy(generation=5))),
            session.copy(binding=binding.copy(grant=grant.copy(daemon=Binder()))))) {
            sync(listOf(initial))
            val oldHost = host()
            val old = requireNotNull(oldHost.entry(before.owner))
            sync(listOf(initial),epoch=other)
            assertNull(oldHost.entry(before.owner))
            old.receipt = ack // A completion still holding the abandoned entry cannot touch the new one.
            assertNull(requireNotNull(host(other).entry(before.owner)).receipt)
            sync(emptyList(),epoch=null)
            assertNull(host(other).entry(before.owner))
        }
    }

    @Test fun replacedClosedOrLockedWindowGetsNoOldHistory() {
        val privateWindow=initial.copy(userId=11)
        val privateOwner=requireNotNull(DexSizeSample.from(privateWindow)).owner
        sync(listOf(privateWindow),setOf(11))
        val locked=requireNotNull(host().entry(privateOwner))
        sync(listOf(privateWindow))
        assertNull(host().entry(privateOwner))
        sync(listOf(privateWindow),setOf(11))
        assertNotSame(locked,host().entry(privateOwner))
        listOf(initial.copy(taskId=205), initial.copy(displayUniqueId="VD-replacement"),
            initial.copy(geometryInstanceSlot=2), initial.copy(shortcutId="other")).forEach { replacement ->
            sync(listOf(initial))
            val old=requireNotNull(host().entry(before.owner))
            old.receipt=ack
            sync(listOf(replacement))
            assertNull(host().entry(before.owner))
            sync(listOf(initial))
            assertNull(requireNotNull(host().entry(before.owner)).receipt)
        }
        sync(emptyList())
        assertNull(host().entry(before.owner))
    }
}

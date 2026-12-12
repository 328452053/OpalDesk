package io.github.lengsukq.opaldesk.extensions.carplay.protocol

import org.junit.Assert.*
import org.junit.Test

class CarPlayHidContactsTest {
    private fun bytes(vararg v:Int)=ByteArray(v.size){v[it].toByte()}
    private val finger=bytes(5,13,9,0x22,0xa1,2,9,0x33,0x15,0,0x25,1,0x75,1,0x95,1,0x81,2,
        0x75,7,0x95,1,0x81,1,5,1,9,0x30,0x15,0,0x26,0xe8,3,0x75,16,0x95,1,0x81,2,
        9,0x31,0x15,0,0x26,0xf4,1,0x75,16,0x95,1,0x81,2,0xc0)
    private val single=bytes(5,13,9,4,0xa1,1)+finger+bytes(0xc0)
    private val multi=bytes(5,13,9,4,0xa1,1)+finger+finger+bytes(0xc0)
    @Test fun mapsPhysicalTouchRangeInsteadOfVideoDimensions(){
        val contact=CarPlayHidContacts.decode(bytes(1,0xf4,1,0xfa,0),single)!!.single()
        assertEquals(0,contact.slot());assertEquals(0.5f,contact.x(),0f);assertEquals(0.5f,contact.y(),0f)
        assertTrue(CarPlayHidContacts.decode(bytes(0,0,0,0,0),single)!!.isEmpty())
    }
    @Test fun rejectsUnknownDescriptorTruncatedReportAndOutOfRange(){
        assertNull(CarPlayHidContacts.decode(bytes(1,0,0,0,0),bytes(5,1)))
        assertNull(CarPlayHidContacts.decode(bytes(1,0,0,0),single))
        assertNull(CarPlayHidContacts.decode(bytes(1,0xe9,3,0,0),single))
        assertNull(CarPlayHidContacts.decode(bytes(1,0,0,0,0,0),single))
    }
    @Test fun twoSlotSnapshotsPreserveContactIds(){
        val contacts=CarPlayHidContacts.decode(bytes(0,1,0,0,0,0,1,1,0xe8,3,0xf4,1),multi)!!
        assertEquals(listOf(0,1),contacts.map{it.slot()});assertEquals(1f,contacts[1].x(),0f);assertEquals(1f,contacts[1].y(),0f)
        assertNull(CarPlayHidContacts.decode(bytes(0,2,0,0,0,0,1,1,0,0,0,0),multi))
    }
}

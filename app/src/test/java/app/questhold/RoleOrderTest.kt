// A cancelled scope freezes springs for deterministic drag distances. Touch input and haptics need a device.
package app.questhold

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import org.junit.Assert.*
import org.junit.Test

class RoleOrderTest {
    private val ids=listOf("host","a","b","c","default")
    private val order=RoleOrder(ids,CoroutineScope(Job().apply { cancel() })).apply {
        ids.forEach { heights[it]=100 }
    }

    @Test fun dragCanCrossSeveralRolesButCannotEscapeItsPermittedRange() {
        assertTrue(order.lift("a",1..3))
        assertTrue(order.drag("a",500f))
        assertEquals(listOf("host","b","c","a","default"),order.ids)
        assertEquals(30f,order.shift("a"),.001f)
        assertEquals(listOf("b","c"),order.drop("a"))
        assertNull(order.dragged)
        assertTrue(order.lift("a",1..3))
        assertTrue(order.drag("a",-500f))
        assertEquals(ids,order.ids)
        assertEquals(listOf("c","b"),order.drop("a"))
    }

    @Test fun thresholdDependsOnTheNeighborAndCancellationRestoresTheOriginalOrder() {
        order.heights["b"]=150
        assertTrue(order.lift("a",1..3))
        assertFalse(order.drag("a",90f))
        assertTrue(order.drag("a",1f))
        assertEquals(listOf("host","b","a","c","default"),order.ids)
        order.cancel("a")
        assertNull(order.dragged)
        assertEquals(ids,order.ids)
        assertTrue(order.drop("a").isEmpty())
    }

    @Test fun aSecondGestureCannotInterruptSavingOrAnotherDrag() {
        order.saving=true
        assertFalse(order.lift("c",1..3))
        order.saving=false
        assertTrue(order.lift("c",1..3))
        assertFalse(order.lift("b",1..3))
        assertFalse(order.drag("b",-100f))
        order.cancel("b")
        assertEquals("c",order.dragged)
        assertTrue(order.drop("c").isEmpty())
        assertEquals(ids,order.ids)
    }

    @Test fun reversingMidGestureCommitsOnlyTheRolesStillCrossed() {
        assertTrue(order.lift("a",1..3))
        assertTrue(order.drag("a",200f))
        assertTrue(order.drag("a",-100f))
        assertEquals(listOf("b"),order.drop("a"))
        assertEquals(listOf("host","b","a","c","default"),order.ids)
    }

    @Test fun returningToTheStartingPositionNeedsNoSave() {
        assertTrue(order.lift("c",1..3))
        assertTrue(order.drag("c",-200f))
        assertTrue(order.drag("c",200f))
        assertTrue(order.drop("c").isEmpty())
        assertEquals(ids,order.ids)
    }
}

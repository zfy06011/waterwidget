package com.water.widget.flutter

import com.water.widget.plugin.xiqueer.model.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AcademicGradePageTest {
    private val current=Semester("20260","秋季",isCurrent=true)
    private val prior=Semester("20251","春季")
    private val terms=suspend { ApiResult.Success(listOf(prior,current.copy(isCurrent=false))) }

    @Test fun firstTermFailureStillAllowsSelectingAnOlderTerm() = runBlocking {
        val result=gradePage("",current,terms) { id ->
            assertEquals(current.id,id)
            ApiResult.Error(ApiError.AUTH_EXPIRED,"续期仍被拒绝")
        }
        assertEquals("20260",result["selected"])
        assertEquals("AUTH_EXPIRED",result["gradeCode"])
        assertEquals(2,(result["options"] as List<*>).size)
        assertFalse(result.containsKey("metrics"))
        val other=gradePage("20251",current,terms) { id ->
            assertEquals(prior.id,id)
            ApiResult.Success(listOf(Grade("course","数据结构",credit=4.0,score="92",gradePoint=3.8,passStatus=PassStatus.PASSED)))
        }
        assertEquals("20251",other["selected"])
        assertNull(other["gradeError"])
        assertEquals("92",((other["rows"] as List<*>).single() as Map<*,*>)["value"])
        assertEquals("3.80",((other["metrics"] as List<*>).last() as Map<*,*>)["value"])
    }

    @Test fun unknownSemesterAndExpiredCatalogueFailWithoutReadingAnotherTerm() {
        val stale=assertThrows(BackendFailure::class.java) {
            runBlocking { gradePage("missing",current,terms){ error("unexpected grade query") } }
        }
        assertEquals("backend_semester",stale.code)
        val expired=assertThrows(BackendFailure::class.java) {
            runBlocking { gradePage("",current,{ApiResult.Error(ApiError.AUTH_EXPIRED,"已过期")}){error("unexpected grade query")} }
        }
        assertEquals("backend_session",expired.code)
        assertTrue(expired.message!!.contains("学期列表"))
    }
}

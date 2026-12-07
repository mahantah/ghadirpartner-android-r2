package ir.ghadirpartner.nativeapp

import org.junit.Test
import org.junit.Assert.assertEquals
import java.text.SimpleDateFormat
import java.util.TimeZone

/** Guard the inclusive opening and exclusive closing boundary in Tehran time. */
class OrderIntakePolicyTest {
    /** A UTC device must observe the same business schedule. */
    @Test fun tehranWindowIsNineUntilEighteen() {
        val zone=TimeZone.getTimeZone("Asia/Tehran")
        val format=SimpleDateFormat("yyyy-MM-dd HH:mm:ss").apply {timeZone=zone}
        val policy=OrderIntakePolicy(zone,9,18)
        mapOf("08:59:59" to false,"09:00:00" to true,"17:59:59" to true,"18:00:00" to false).forEach { (time,expected) ->
            assertEquals(time,expected,policy.current(requireNotNull(format.parse("2026-12-07 $time")).time))
        }
    }
}

package com.family.babygrowth

import com.family.babygrowth.data.CareKind
import com.family.babygrowth.ui.care.CARE_ACTION_FILTER_SLEEP
import com.family.babygrowth.ui.care.CareEntryActionPolicy
import com.family.babygrowth.ui.care.CareFilter
import com.family.babygrowth.ui.care.CareOpenAction
import com.family.babygrowth.ui.health.HealthSubTab
import com.family.babygrowth.work.VaccineNotifications
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class V45NavigationAndHubTest {

    @Test
    fun notificationDeepLinkParser_parsesVaccineTargetAndChildId() {
        val parsed = NotificationDeepLinkParser.parse(VaccineNotifications.NAV_TARGET_HEALTH_VACCINE, 42L)
        assertEquals(NotificationDeepLink(HealthSubTab.VACCINE, 42L), parsed)

        val noChild = NotificationDeepLinkParser.parse(VaccineNotifications.NAV_TARGET_HEALTH_VACCINE, -1L)
        assertEquals(NotificationDeepLink(HealthSubTab.VACCINE, null), noChild)

        assertNull(NotificationDeepLinkParser.parse(null, 42L))
        assertNull(NotificationDeepLinkParser.parse("unknown_target", 42L))
    }

    @Test
    fun careEntryActionPolicy_distinguishesSleepFilterFromNewSheet() {
        assertEquals(
            CareOpenAction.FocusFilter(CareFilter.SLEEP),
            CareEntryActionPolicy.resolve(CARE_ACTION_FILTER_SLEEP),
        )
        assertEquals(
            CareOpenAction.OpenSheet(CareKind.SLEEP),
            CareEntryActionPolicy.resolve(CareKind.SLEEP),
        )
        assertEquals(
            CareOpenAction.OpenSheet(CareKind.FORMULA),
            CareEntryActionPolicy.resolve(CareKind.FORMULA),
        )
        assertNull(CareEntryActionPolicy.resolve(null))
        assertNull(CareEntryActionPolicy.resolve("INVALID"))
    }

    @Test
    fun healthSubTab_fromIndexDefaultsSafelyToVaccine() {
        assertEquals(HealthSubTab.VACCINE, HealthSubTab.fromIndex(0))
        assertEquals(HealthSubTab.MEDICAL, HealthSubTab.fromIndex(1))
        assertEquals(HealthSubTab.CHECKUP, HealthSubTab.fromIndex(2))
        assertEquals(HealthSubTab.VACCINE, HealthSubTab.fromIndex(-1))
        assertEquals(HealthSubTab.VACCINE, HealthSubTab.fromIndex(99))
    }

    @Test
    fun careFilter_splitsMilkIntoFormulaAndBreast() {
        assertEquals(
            listOf("全部", "奶粉", "母乳", "睡眠", "尿布", "辅食"),
            CareFilter.entries.map { it.label },
        )
        assertEquals(
            listOf(CareKind.FORMULA, CareKind.BOTTLE),
            CareFilter.FORMULA.kinds,
        )
        assertEquals(
            listOf(CareKind.BREAST),
            CareFilter.BREAST.kinds,
        )
    }
}

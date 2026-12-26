package com.v2ray.ang.handler

import com.v2ray.ang.dto.ConfigGroup
import com.v2ray.ang.dto.PortalPlan
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.dto.entities.SubscriptionItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NekoAccountTest {
    private fun plan(id: String, url: String, used: Long = 5) = PortalPlan(id, "Plan $id", url, 70, used, 90)
    private fun sub(guid: String, url: String, plan: String? = null, updated: Long = 1) =
        SubscriptionCache(guid, SubscriptionItem(remarks = guid, url = url, lastUpdated = updated, accountPlan = plan))

    private fun match(subs: List<SubscriptionCache>, vararg plans: PortalPlan) =
        NekoAccount.match(subs, plans.toList()) { it.startsWith("https://") }

    private fun grouped(id: String, vararg keys: String) =
        plan(id, "https://x/$id").copy(groups = keys.map { ConfigGroup(it, it, 2, "https://x/$id/$it#n") })

    @Test
    fun `adds every plan and leaves what the user added`() {
        val changes = match(listOf(sub("other", "https://y/Z")), plan("2-1", "https://x/B"), plan("3-1", "http://x/C"), plan("4-1", "https://x/D"))
        assertTrue(changes.remove.isEmpty())
        assertTrue(changes.unusable)
        assertEquals(listOf("2-1", "4-1"), changes.save.map { it.subscription.accountPlan })
        assertEquals(changes.save, changes.fetch)
        assertEquals(90, changes.save[0].subscription.usageInfo?.total)
    }

    @Test
    fun `each group becomes a subscription of its own`() {
        val changes = match(listOf(sub("old", "https://x/1-1", "1-1")), grouped("1-1", "tiktok", "vnpt", "viettel"), grouped("2-1", "tiktok"))
        assertEquals(listOf("TIKTOK", "VNPT", "VIETTEL", "TIKTOK 2"), changes.fetch.map { it.subscription.remarks })
        assertEquals("1-1/vnpt" to "https://x/1-1/vnpt#n", changes.save[1].subscription.let { it.accountPlan to it.url })
        assertEquals(listOf("old"), changes.remove)
        val known = changes.save.onEach { it.subscription.lastUpdated = 9 }
        assertTrue(match(known, grouped("1-1", "tiktok", "vnpt", "viettel"), grouped("2-1", "tiktok")).let { it.save.isEmpty() && it.remove.isEmpty() })
        // No server at the moment is not the end of the plan; one group that is gone is the end of that group.
        assertTrue(match(known, grouped("1-1"), grouped("2-1", "tiktok")).let { it.save.isEmpty() && it.fetch.isEmpty() && it.remove.isEmpty() })
        assertEquals(listOf(known[1].guid), match(known, grouped("1-1", "tiktok", "viettel"), grouped("2-1", "tiktok")).remove)
    }

    @Test
    fun `a plan the user had added by hand is shown as a plan and stays theirs`() {
        val adopted = match(listOf(sub("mine", "https://x/A#name")), plan("1-1", "https://x/A#x"))
        assertTrue(adopted.fetch.isEmpty() && adopted.remove.isEmpty())
        val item = adopted.save.single()
        assertEquals(listOf("mine", "1-1", true, "mine"), listOf(item.guid, item.subscription.accountPlan, item.subscription.accountOwn, item.subscription.remarks))
        assertTrue(match(adopted.save, plan("1-1", "https://x/A")).save.isEmpty())
        assertEquals("https://x/A2", match(adopted.save, plan("1-1", "https://x/A2")).fetch.single().subscription.url)
        val left = match(adopted.save)
        assertTrue(left.remove.isEmpty())
        assertNull(left.save.single().subscription.accountPlan)
        assertEquals(false, left.save.single().subscription.accountOwn)
    }

    @Test
    fun `a plan with another id but the same address is not added twice`() {
        val changes = match(listOf(sub("a", "https://x/A", "1-1")), plan("7-1", "https://x/A"))
        assertTrue(changes.remove.isEmpty() && changes.fetch.isEmpty())
        assertEquals("7-1", changes.save.single().subscription.accountPlan)
        assertEquals(false, changes.save.single().subscription.accountOwn)
    }

    @Test
    fun `only usage changes without a download`() {
        val known = match(emptyList(), plan("2-1", "https://x/B")).save.onEach { it.subscription.lastUpdated = 9 }
        assertTrue(match(known, plan("2-1", "https://x/B#new")).let { it.save.isEmpty() && it.fetch.isEmpty() })
        val changes = match(known, plan("2-1", "https://x/B", used = 6))
        assertTrue(changes.fetch.isEmpty())
        assertEquals(6, changes.save.single().subscription.usageInfo?.used)
    }

    @Test
    fun `another UUID keeps the subscription and downloads again until it worked`() {
        val changes = match(listOf(sub("a", "https://x/B", "2-1")), plan("2-1", "https://x/B2"))
        assertEquals("a", changes.fetch.single().guid)
        assertEquals("a", changes.fetch.single().subscription.remarks)
        assertEquals("https://x/B2", changes.save.single().subscription.url)
        assertEquals(1, match(changes.save, plan("2-1", "https://x/B2")).fetch.size)
    }

    @Test
    fun `takes away only plans of the account that ended`() {
        val subs = listOf(sub("a", "https://x/A", "1-1"), sub("b", "https://x/B", "2-1"), sub("mine", "https://x/M"))
        assertEquals(listOf("a"), match(subs, plan("2-1", "https://x/B")).remove)
        assertEquals(listOf("a", "b"), match(subs).remove)
    }

    @Test
    fun `reads the portal`() {
        val ok = NekoPortal.read(200, """{"ok":true,"token":"t","user":{"username":"u","name":"N"},"busy":false,"plans":[{"id":"1-1","name":"A","url":"https://x","expires":7,"used":1,"quota":2}]}""")
        assertEquals(NekoPortal.Kind.Ok, ok.kind)
        assertEquals("1-1", ok.answer.plans?.single()?.id)
        assertNull(NekoPortal.read(200, """{"ok":true,"busy":true,"plans":null}""").answer.plans)
        assertEquals(NekoPortal.Kind.NeedOtp, NekoPortal.read(401, """{"need_otp":true,"error":"x"}""").kind)
        assertEquals(NekoPortal.Kind.SignedOut, NekoPortal.read(401, """{"login":true,"error":"x"}""").kind)
        assertEquals("x", NekoPortal.read(429, """{"error":"x"}""").answer.error)
        listOf(503 to "<html>", 200 to "<html>", 200 to "", 502 to "{}", 200 to "{bad").forEach { (code, text) ->
            assertEquals(NekoPortal.Kind.Unreachable, NekoPortal.read(code, text).kind, text)
        }
    }
}

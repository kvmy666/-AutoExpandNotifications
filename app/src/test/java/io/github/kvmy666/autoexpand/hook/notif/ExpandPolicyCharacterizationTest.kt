package io.github.kvmy666.autoexpand.hook.notif

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Characterization of [ExpandPolicy] **as it is today**.
 *
 * These tests pin current behaviour, including behaviour that looks wrong. Do not "fix" the
 * policy to make one of them greener; update the test and the review note together.
 */
class ExpandPolicyCharacterizationTest {

    private fun facts(
        key: String = "0|com.app|1|null|10",
        pkg: String? = "com.app",
        groupKey: String? = null,
        onKeyguard: Boolean = false,
        isHeadsUp: Boolean = false,
        isPinned: Boolean = false,
        isChildInGroup: Boolean = false,
        isSummaryWithChildren: Boolean = false,
        isGroupSummary: Boolean = false,
        expandedUngated: Boolean = false,
        hasUserChangedExpansion: Boolean = false,
        userExpanded: Boolean = false,
        groupExpanded: Boolean = false,
        groupUserCollapsed: Boolean = false,
        childCollapseDone: Boolean = false,
        pipelineGrouped: Boolean? = null,
        pkgHasLiveSummary: Boolean = false,
    ) = RowFacts(
        key = key,
        pkg = pkg,
        groupKey = groupKey,
        onKeyguard = onKeyguard,
        isHeadsUp = isHeadsUp,
        isPinned = isPinned,
        isChildInGroup = isChildInGroup,
        isSummaryWithChildren = isSummaryWithChildren,
        isGroupSummary = isGroupSummary,
        expandedUngated = expandedUngated,
        hasUserChangedExpansion = hasUserChangedExpansion,
        userExpanded = userExpanded,
        groupExpanded = groupExpanded,
        groupUserCollapsed = groupUserCollapsed,
        childCollapseDone = childCollapseDone,
        pipelineGrouped = pipelineGrouped,
        pkgHasLiveSummary = pkgHasLiveSummary,
    )

    private fun prefs(
        shade: Boolean = true,
        lockscreen: Boolean = true,
        excluded: Set<String> = emptySet(),
        parents: Boolean = false,
        children: Boolean = false,
    ) = PrefsFacts(
        shadeEnabled = shade,
        lockscreenEnabled = lockscreen,
        excludedApps = excluded,
        groupParentsEnabled = parents,
        groupChildrenEnabled = children,
    )

    private fun decide(
        facts: RowFacts,
        prefs: PrefsFacts = prefs(),
        backedOff: Boolean = false,
    ): Decision = ExpandPolicy.decide(facts, prefs, backedOff)

    // ── decisions ────────────────────────────────────────────────────────────

    @Test
    fun `PD-Expand eligible single that is not expanded`() {
        assertEquals(Decision.Expand, decide(facts()))
    }

    @Test
    fun `PD-ExpandGroup an attached, still-closed summary with parents on`() {
        val summary = facts(
            groupKey = "0|com.app|g:chat",
            isSummaryWithChildren = true,
            isGroupSummary = true,
            groupExpanded = false,
        )
        assertEquals(Decision.ExpandGroup, decide(summary, prefs(parents = true)))

        val alreadyOpen = summary.copy(groupExpanded = true)
        assertEquals(Decision.AlreadyExpanded, decide(alreadyOpen, prefs(parents = true)))
    }

    @Test
    fun `PD-Collapse an expanded group child while children are off, once`() {
        val child = facts(
            groupKey = "0|com.app|g:chat",
            isChildInGroup = true,
            expandedUngated = true,
        )
        assertEquals(Decision.Collapse, decide(child))

        val alreadyCollapsedOnce = child.copy(childCollapseDone = true)
        assertEquals(Decision.Skip(Decision.Reason.GroupChild), decide(alreadyCollapsedOnce))

        val notExpanded = child.copy(expandedUngated = false)
        assertEquals(Decision.Skip(Decision.Reason.GroupChild), decide(notExpanded))
    }

    @Test
    fun `PD-AlreadyExpanded expanded single is left alone`() {
        assertEquals(Decision.AlreadyExpanded, decide(facts(expandedUngated = true)))
    }

    @Test
    fun `PD-BACKOFF-TOKEN only BackedOff keeps the lock-screen token`() {
        assertFalse(Decision.Reason.BackedOff.clearsLockscreenToken)

        var otherReasons = 0
        for (reason in Decision.Reason.values()) {
            if (reason == Decision.Reason.BackedOff) continue
            otherReasons++
            assertTrue("$reason must clear the token", reason.clearsLockscreenToken)
        }
        assertEquals("all reasons except BackedOff", 12, otherReasons)
    }

    // ── skip reasons ─────────────────────────────────────────────────────────

    @Test
    fun `PT-FeatureOff the surface's toggle is off`() {
        assertEquals(
            Decision.Skip(Decision.Reason.FeatureOff),
            decide(facts(), prefs(shade = false)),
        )
        assertEquals(
            Decision.Skip(Decision.Reason.FeatureOff),
            decide(facts(onKeyguard = true), prefs(lockscreen = false)),
        )
    }

    @Test
    fun `PT-PkgExcluded excluded package is untouched`() {
        assertEquals(
            Decision.Skip(Decision.Reason.PkgExcluded),
            decide(facts(pkg = "com.app"), prefs(excluded = setOf("com.app"))),
        )
    }

    @Test
    fun `PT-HeadsUp heads-up is frozen before any other check`() {
        assertEquals(
            Decision.Skip(Decision.Reason.HeadsUp),
            decide(facts(isHeadsUp = true), prefs(shade = false)),
        )
    }

    @Test
    fun `PT-Pinned pinned row is frozen`() {
        assertEquals(
            Decision.Skip(Decision.Reason.Pinned),
            decide(facts(isPinned = true)),
        )
    }

    @Test
    fun `PT-GroupChild child while the children toggle is off and already collapsed`() {
        assertEquals(
            Decision.Skip(Decision.Reason.GroupChild),
            decide(facts(groupKey = "0|com.app|g:chat", isChildInGroup = true)),
        )
    }

    @Test
    fun `PT-UserCollapsed the user's collapse wins`() {
        assertEquals(
            Decision.Skip(Decision.Reason.UserCollapsed),
            decide(facts(hasUserChangedExpansion = true, userExpanded = false)),
        )
    }

    @Test
    fun `PT-GroupSummary the reason is unreachable today`() {
        // The enum constant exists, but no branch in ExpandPolicy returns it: an open summary is
        // AlreadyExpanded, a closed one ExpandGroup, and the other summary shapes skip for
        // GroupOnKeyguard / GroupNotReady / GroupParentsOff / UserCollapsed.
        val open = facts(
            groupKey = "0|com.app|g:chat",
            isSummaryWithChildren = true,
            isGroupSummary = true,
            groupExpanded = true,
        )
        assertEquals(Decision.AlreadyExpanded, decide(open, prefs(parents = true)))
        assertNotEquals(
            Decision.Skip(Decision.Reason.GroupSummary),
            decide(open, prefs(parents = true)),
        )

        assertTrue(
            "the constant still exists in the public API",
            Decision.Reason.values().contains(Decision.Reason.GroupSummary),
        )
    }

    @Test
    fun `PT-BackedOff a backed-off key stops writing`() {
        assertEquals(
            Decision.Skip(Decision.Reason.BackedOff),
            decide(facts(), backedOff = true),
        )
    }

    @Test
    fun `PT-GroupParentsOff summary left closed when the parents toggle is off`() {
        assertEquals(
            Decision.Skip(Decision.Reason.GroupParentsOff),
            decide(
                facts(
                    groupKey = "0|com.app|g:chat",
                    isSummaryWithChildren = true,
                    isGroupSummary = true,
                ),
                prefs(parents = false),
            ),
        )
    }

    @Test
    fun `PT-GroupOnKeyguard a summary on the lock screen is never opened`() {
        assertEquals(
            Decision.Skip(Decision.Reason.GroupOnKeyguard),
            decide(
                facts(
                    groupKey = "0|com.app|g:chat",
                    onKeyguard = true,
                    isSummaryWithChildren = true,
                    isGroupSummary = true,
                ),
                prefs(parents = true),
            ),
        )
    }

    @Test
    fun `PT-GroupNotReady summary whose children have not attached`() {
        assertEquals(
            Decision.Skip(Decision.Reason.GroupNotReady),
            decide(
                facts(
                    groupKey = "0|com.app|g:chat",
                    isSummaryWithChildren = false,
                    isGroupSummary = true,
                ),
                prefs(parents = true),
            ),
        )
    }

    @Test
    fun `PT-GroupCollapsed children on but the group is still closed`() {
        assertEquals(
            Decision.Skip(Decision.Reason.GroupCollapsed),
            decide(
                facts(groupKey = "0|com.app|g:chat", isChildInGroup = true),
                prefs(parents = true, children = true),
            ),
        )
    }

    @Test
    fun `PT-Internal the HUD container key is never a notification`() {
        assertEquals(
            Decision.Skip(Decision.Reason.Internal),
            decide(facts(key = "-2|com.android.systemui|1|null|0", pkg = "com.android.systemui")),
        )
    }

    // ── classification ───────────────────────────────────────────────────────

    @Test
    fun `PC-PIPE-TRUE pipeline grouping wins over a group key without the marker`() {
        val f = facts(groupKey = "0|com.app|c:0channel_42", pipelineGrouped = true)
        assertFalse("a bare c: key does not match GROUP_MARKER", f.belongsToGroup)
        assertTrue("the pipeline says it is a child", f.isGroupChild)
    }

    @Test
    fun `PC-PIPE-FALSE-SUM a re-parented child with a live summary is still a child`() {
        val f = facts(
            groupKey = "0|com.app|g:chat",
            pipelineGrouped = false,
            pkgHasLiveSummary = true,
        )
        assertTrue(f.belongsToGroup)
        assertTrue(f.isGroupChild)
    }

    @Test
    fun `PC-PIPE-FALSE-NOSUM a genuinely standalone marked row is a single`() {
        val f = facts(
            groupKey = "0|com.app|g:chat",
            pipelineGrouped = false,
            pkgHasLiveSummary = false,
        )
        assertTrue(f.belongsToGroup)
        assertFalse(f.isGroupChild)
    }

    @Test
    fun `PC-PIPE-NULL-MARKER unknown pipeline falls back to the group marker`() {
        val f = facts(groupKey = "0|com.app|g:chat", pipelineGrouped = null)
        assertTrue(f.belongsToGroup)
        assertTrue(f.isGroupChild)
    }

    @Test
    fun `PC-PIPE-NULL-CKEY unknown pipeline plus a bare channel key is a single`() {
        val f = facts(groupKey = "0|com.app|c:0channel_42", pipelineGrouped = null)
        assertFalse("AGENTS records real Telegram keys with c:, not |g:", f.belongsToGroup)
        assertFalse(f.isGroupChild)
        assertEquals("classified as an ordinary single", Decision.Expand, decide(f))
    }

    @Test
    fun `PC-INTERNAL the -2 prefix identifies SystemUI's own HUD row`() {
        assertEquals("-2|", RowFacts.INTERNAL_KEY_PREFIX)
        assertTrue("-2|com.android.systemui|1|null|0".startsWith(RowFacts.INTERNAL_KEY_PREFIX))
        assertFalse("0|com.app|1|null|10".startsWith(RowFacts.INTERNAL_KEY_PREFIX))
    }

    @Test
    fun `PC-AGGREGATE an Android 16 bundle marker is a child, not a single`() {
        val f = facts(groupKey = "0|com.app|g:Aggregate_AlertingSection")
        assertTrue(f.isSystemAggregate)
        assertTrue(f.belongsToGroup)
        assertTrue(f.isGroupChild)
        assertEquals(
            Decision.Skip(Decision.Reason.GroupChild),
            decide(f),
        )
    }

    @Test
    fun `PC-SUMMARY a summary is never a child, even when the view flags disagree`() {
        val f = facts(
            groupKey = "0|com.app|g:chat",
            isChildInGroup = true,
            isSummaryWithChildren = true,
            isGroupSummary = true,
        )
        assertTrue(f.belongsToGroup)
        assertFalse("isGroupSummary short-circuits isGroupChild", f.isGroupChild)

        // The summary branch is evaluated before the child branch: children off does not matter.
        assertEquals(
            Decision.ExpandGroup,
            decide(f, prefs(parents = true, children = false)),
        )
    }

    @Test
    fun `PC-USER-COLLAPSED userCollapsed is hasUserChangedExpansion and not userExpanded`() {
        val collapsed = facts(hasUserChangedExpansion = true, userExpanded = false)
        assertTrue(collapsed.userCollapsed)
        assertEquals(
            Decision.Skip(Decision.Reason.UserCollapsed),
            decide(collapsed),
        )

        val reopened = collapsed.copy(userExpanded = true)
        assertFalse(reopened.userCollapsed)
    }
}

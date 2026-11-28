package com.pavan.kriya.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentLoopTest {

    @Test
    fun `scripted brain replays fixed actions then returns done`() {
        val brain = ScriptedBrain(
            listOf(
                AgentAction.Tap(1),
                AgentAction.Type(2, "hello"),
                AgentAction.Done("finished")
            )
        )

        assertEquals(AgentAction.Tap(1), brain.nextAction("test", "", emptyList()))
        assertEquals(AgentAction.Type(2, "hello"), brain.nextAction("test", "", emptyList()))
        assertEquals(AgentAction.Done("finished"), brain.nextAction("test", "", emptyList()))
        assertTrue(brain.nextAction("test", "", emptyList()) is AgentAction.Done)
    }

    @Test
    fun `scripted brain parses semicolon script and resolves screen targets`() {
        val sampleScreen = """
            Package: com.google.android.youtube
            [1] TextView "Search" (10,20,100,80)
            [2] ImageView desc="Search" [click] (900,20,1000,80)
            [3] EditText "Search YouTube" [edit,click] (100,20,880,80)
            [4] RecyclerView [scroll] (0,200,1080,2000)
            [5] ViewGroup "Lo-fi Beats Live" [click] (0,220,1080,620)
        """.trimIndent()

        val brain = ScriptedBrain.fromScript(
            "open YouTube; tap Search; type lo-fi; enter; tap first result; scroll down; back; home; wait 500; done"
        )

        assertEquals(AgentAction.OpenApp("YouTube"), brain.nextAction("", sampleScreen, emptyList()))
        assertEquals(AgentAction.Tap(2), brain.nextAction("", sampleScreen, emptyList()))
        assertEquals(AgentAction.Type(3, "lo-fi"), brain.nextAction("", sampleScreen, emptyList()))
        assertEquals(AgentAction.Enter, brain.nextAction("", sampleScreen, emptyList()))
        assertEquals(AgentAction.TapFirstResult, brain.nextAction("", sampleScreen, emptyList()))
        assertEquals(AgentAction.Scroll(null, ScrollDirection.DOWN), brain.nextAction("", sampleScreen, emptyList()))
        assertEquals(AgentAction.Back, brain.nextAction("", sampleScreen, emptyList()))
        assertEquals(AgentAction.Home, brain.nextAction("", sampleScreen, emptyList()))
        assertEquals(AgentAction.Wait(500L), brain.nextAction("", sampleScreen, emptyList()))
        assertTrue(brain.nextAction("", sampleScreen, emptyList()) is AgentAction.Done)
    }

    @Test
    fun `ad filter matches ad markers as whole words and ignores Adele or Advanced`() {
        assertNotNull(AdFilter.matchText("Sponsored"))
        assertNotNull(AdFilter.matchText("Ad · Example Corp"))
        assertNotNull(AdFilter.matchText("Ad"))
        assertNotNull(AdFilter.matchText("Ads"))
        assertNotNull(AdFilter.matchText("Promoted by Brand"))
        assertNotNull(AdFilter.matchText("Learn more"))
        assertNotNull(AdFilter.matchText("Install"))
        assertNotNull(AdFilter.matchText("Shop now"))
        assertNotNull(AdFilter.matchText("Visit site"))
        assertNotNull(AdFilter.matchText("Visit advertiser"))
        assertNotNull(AdFilter.matchText("Download"))
        assertNotNull(AdFilter.matchText("Sign up"))
        assertNotNull(AdFilter.matchText("Get offer"))

        assertNull(AdFilter.matchText("Adele - Hello (Official Video)"))
        assertNull(AdFilter.matchText("Advanced Kotlin Coroutines"))
        assertNull(AdFilter.matchText("Lo-fi hip hop radio"))
    }

    @Test
    fun `scripted brain keeps cursor on missing target so retry can succeed`() {
        val emptyScreen = "Package: com.example\n"
        val readyScreen = "Package: com.example\n[1] Button \"Confirm\" [click] (10,10,200,80)"

        val brain = ScriptedBrain.fromScript("tap Confirm; done")
        val firstAttempt = brain.nextAction("", emptyScreen, emptyList())
        assertTrue(firstAttempt is AgentAction.Error)

        val secondAttempt = brain.nextAction("", readyScreen, emptyList())
        assertEquals(AgentAction.Tap(1), secondAttempt)
        assertTrue(brain.nextAction("", readyScreen, emptyList()) is AgentAction.Done)
    }

    @Test
    fun `sensitive label detector catches send, pay, delete, buy, post, confirm`() {
        assertTrue(AgentLoop.isSensitiveLabel("Send"))
        assertTrue(AgentLoop.isSensitiveLabel("Pay ₹500"))
        assertTrue(AgentLoop.isSensitiveLabel("Delete chat"))
        assertTrue(AgentLoop.isSensitiveLabel("Buy Now"))
        assertTrue(AgentLoop.isSensitiveLabel("Post comment"))
        assertTrue(AgentLoop.isSensitiveLabel("Confirm order"))

        assertFalse(AgentLoop.isSensitiveLabel("Settings"))
        assertFalse(AgentLoop.isSensitiveLabel("Search"))
        assertFalse(AgentLoop.isSensitiveLabel(""))
    }

    @Test
    fun `llm brain parses strict json actions, fences, synonyms, numeric targets, and bounded prompts`() {
        assertEquals(
            AgentAction.OpenApp("YouTube"),
            LlmBrain.parseJsonAction("""{"action":"open_app","name":"YouTube"}""")
        )
        assertEquals(
            AgentAction.TapTarget("Search"),
            LlmBrain.parseJsonAction("""```json
{"action":"click","target":"Search"}
```""")
        )
        assertEquals(
            AgentAction.Tap(4),
            LlmBrain.parseJsonAction("""Sure! {"action":"press","target":4}""")
        )
        assertEquals(
            AgentAction.Type(3, "Telugu songs"),
            LlmBrain.parseJsonAction("""{"action":"input","target":"3","text":"Telugu songs"}""")
        )
        assertEquals(
            AgentAction.Type(2, "Telugu songs"),
            LlmBrain.parseJsonAction("""{"action":"write","target":2}""", task = "search Telugu songs on YouTube")
        )
        assertEquals(
            AgentAction.Enter,
            LlmBrain.parseJsonAction("""{"action":"search_enter"}""")
        )
        assertEquals(
            AgentAction.Done("Finished"),
            LlmBrain.parseJsonAction("""{"action":"finish","summary":"Finished"}""")
        )
        assertNull(LlmBrain.parseJsonAction("not valid json"))

        val manyNodes = (1..40).joinToString("\n") {
            "[$it] Button \"Very Long Button Label Number $it That Exceeds Thirty Chars\" [click] (0,0,100,50)"
        }
        val prompt = LlmBrain.buildUserPrompt("open YouTube", "Package: com.test\n$manyNodes", listOf("a1", "a2", "a3", "a4"))
        assertTrue(LlmBrain.estimateTokenCount(prompt) < 800)
        assertFalse(prompt.contains("[21]"))
        assertFalse(prompt.contains("a1"))
        assertTrue(prompt.contains("a4"))
    }

    @Test
    fun `task planner validates few-shot scripts and strips markdown fences`() {
        val rawWithFence = """
            ```
            open youtube; tap Search; type Telugu songs; enter; tap first result; done
            ```
        """.trimIndent()
        assertEquals(
            "open youtube; tap Search; type Telugu songs; enter; tap first result; done",
            TaskPlanner.extractAndValidatePlan(rawWithFence)
        )
        assertEquals(
            "open settings; tap Display; tap Dark theme; done",
            TaskPlanner.extractAndValidatePlan("open settings; tap Display; tap Dark theme; done")
        )
        assertNull(TaskPlanner.extractAndValidatePlan("Sure, here is how you do it!"))
        assertEquals(
            "om telugu trailer",
            TaskPlanner.extractSearchQueryFromTask("open youtube and search for om telugu trailer and play it")
        )
        assertEquals(
            "arijit songs",
            TaskPlanner.extractSearchQueryFromTask("play arijit songs on spotify")
        )
    }

    @Test
    fun `generic search falls back to top-right clickable icon when unlabeled`() {
        val screen = """
            Package: com.example.music
            [1] TextView "Home" (20,40,200,120)
            [2] ImageButton "unlabeled ImageButton" [click] (940,40,1040,120)
        """.trimIndent()
        val nodes = ScriptedBrain.parseScreenNodes(screen)
        val match = ScriptedBrain.findBestTapMatch(nodes, "Search")
        assertEquals(2, match?.index)
    }

    @Test
    fun `intent classifier separates open, generic play, specific search, settings, and messaging`() {
        assertEquals(TaskIntent.OPEN_ONLY, TaskPlanner.classifyIntent("open spotify"))
        assertEquals(TaskIntent.PLAY_GENERIC, TaskPlanner.classifyIntent("open spotify play songs"))
        assertEquals(TaskIntent.PLAY_GENERIC, TaskPlanner.classifyIntent("play music on youtube music"))
        assertEquals(TaskIntent.PLAY_GENERIC, TaskPlanner.classifyIntent("play my recently played playlist on spotify"))
        assertEquals(TaskIntent.SEARCH_SPECIFIC, TaskPlanner.classifyIntent("play veera veera song on spotify"))
        assertEquals(TaskIntent.SEARCH_SPECIFIC, TaskPlanner.classifyIntent("search om telugu trailer on youtube"))
        assertEquals(TaskIntent.SETTINGS_TOGGLE, TaskPlanner.classifyIntent("turn on dark mode"))
        assertEquals(TaskIntent.MESSAGE_CONTACT, TaskPlanner.classifyIntent("open whatsapp chat with ravi"))
    }
}

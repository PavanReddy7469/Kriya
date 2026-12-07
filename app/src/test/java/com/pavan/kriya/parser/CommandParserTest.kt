package com.pavan.kriya.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandParserTest {

    @Test
    fun `parses alarm commands`() {
        assertEquals(
            ParsedCommand.SetAlarm(hour = 6, minute = 0, label = null),
            CommandParser.parse("set alarm 6am")
        )
        assertEquals(
            ParsedCommand.SetAlarm(hour = 18, minute = 30, label = null),
            CommandParser.parse("wake me at 6:30 pm")
        )
        assertEquals(
            ParsedCommand.SetAlarm(hour = 0, minute = 15, label = null),
            CommandParser.parse("set an alarm for 12:15 am")
        )
        assertEquals(
            ParsedCommand.SetAlarm(hour = 7, minute = 45, label = "gym"),
            CommandParser.parse("alarm 07:45 gym")
        )
    }

    @Test
    fun `parses call commands`() {
        assertEquals(
            ParsedCommand.CallContact("amma"),
            CommandParser.parse("call amma")
        )
        assertEquals(
            ParsedCommand.CallContact("Ravi Kumar"),
            CommandParser.parse("dial Ravi Kumar")
        )
        assertEquals(
            ParsedCommand.CallContact("amma", simQuery = "sim 2"),
            CommandParser.parse("call amma from sim 2")
        )
        assertEquals(
            ParsedCommand.CallContact("9876543210"),
            CommandParser.parse("call 9876543210")
        )
        assertEquals(
            ParsedCommand.Redial(RedialType.LAST_CALL),
            CommandParser.parse("call back")
        )
        assertEquals(
            ParsedCommand.Redial(RedialType.LAST_MISSED),
            CommandParser.parse("call the last missed call")
        )
        assertEquals(
            ParsedCommand.CallControl(CallControlAction.SPEAKER_ON),
            CommandParser.parse("speaker on")
        )
        assertEquals(
            ParsedCommand.CallControl(CallControlAction.END_CALL),
            CommandParser.parse("end call")
        )
    }

    @Test
    fun `parses whatsapp commands`() {
        assertEquals(
            ParsedCommand.SendWhatsApp(contactQuery = "Ravi", message = "hi"),
            CommandParser.parse("WhatsApp Ravi hi")
        )
        assertEquals(
            ParsedCommand.SendWhatsApp(contactQuery = "amma", message = "reached safely"),
            CommandParser.parse("send wp to amma reached safely")
        )
        assertEquals(
            ParsedCommand.SendWhatsApp(contactQuery = "Ravi", message = "on my way"),
            CommandParser.parse("message Ravi on whatsapp on my way")
        )
        assertEquals(
            ParsedCommand.SendWhatsApp(contactQuery = "Ravi", message = "hi", useBusiness = true),
            CommandParser.parse("whatsapp2 Ravi hi")
        )
        assertEquals(
            ParsedCommand.SendWhatsApp(contactQuery = "Ravi", message = "invoice sent", useBusiness = true),
            CommandParser.parse("wa business Ravi invoice sent")
        )
        assertEquals(
            ParsedCommand.SendWhatsApp(contactQuery = "Ravi", message = "hi", useBusiness = true),
            CommandParser.parse("whatsapp Ravi hi from business")
        )
    }

    @Test
    fun `parses sms commands`() {
        assertEquals(
            ParsedCommand.SendSms(contactQuery = "Ravi", message = "running 10 mins late"),
            CommandParser.parse("sms Ravi running 10 mins late")
        )
        assertEquals(
            ParsedCommand.SendSms(contactQuery = "amma", message = "reached safely"),
            CommandParser.parse("text amma reached safely")
        )
        assertEquals(
            ParsedCommand.SendSms(contactQuery = "Ravi", message = "hello there"),
            CommandParser.parse("send sms to Ravi hello there")
        )
        assertEquals(
            ParsedCommand.SendSms(contactQuery = "Ravi", message = "on my way"),
            CommandParser.parse("message Ravi on my way")
        )
        assertEquals(
            ParsedCommand.SendSms(contactQuery = "Ravi Kumar", message = "I will be late"),
            CommandParser.parse("send message to Ravi Kumar saying I will be late")
        )
        assertEquals(
            ParsedCommand.SendSms(contactQuery = "Ravi", message = "hi", simQuery = "sim 2"),
            CommandParser.parse("sms Ravi hi from sim 2")
        )
        assertEquals(
            ParsedCommand.SendSms(contactQuery = "amma", message = "reached", simQuery = "jio"),
            CommandParser.parse("text amma reached from jio")
        )
    }

    @Test
    fun `parses open app commands`() {
        assertEquals(
            ParsedCommand.OpenApp("YouTube"),
            CommandParser.parse("open YouTube")
        )
        assertEquals(
            ParsedCommand.OpenApp("Spotify"),
            CommandParser.parse("launch Spotify")
        )
        assertTrue(
            CommandParser.parse("open youtube and search for om telugu trailer and play it")
                is ParsedCommand.Unknown
        )
        assertTrue(
            CommandParser.parse("open Spotify play songs")
                is ParsedCommand.Unknown
        )
        assertTrue(
            CommandParser.parse("open UnknownApp") { false }
                is ParsedCommand.Unknown
        )
    }

    @Test
    fun `returns unknown for unrecognized text`() {
        val result = CommandParser.parse("what is the weather")
        assertTrue(result is ParsedCommand.Unknown)
    }

    @Test
    fun `parses flashlight and volume and ringer commands`() {
        assertEquals(ParsedCommand.Flashlight(true), CommandParser.parse("turn on flashlight"))
        assertEquals(ParsedCommand.Flashlight(false), CommandParser.parse("torch off"))
        assertEquals(ParsedCommand.Volume(VolumeAction.UP), CommandParser.parse("volume up"))
        assertEquals(ParsedCommand.Volume(VolumeAction.SET_PERCENT, 70), CommandParser.parse("set volume to 70%"))
        assertEquals(ParsedCommand.Volume(VolumeAction.MUTE), CommandParser.parse("mute volume"))
        assertEquals(ParsedCommand.Ringer(RingerMode.SILENT), CommandParser.parse("silent mode"))
        assertEquals(ParsedCommand.Ringer(RingerMode.VIBRATE), CommandParser.parse("ringer vibrate"))
    }

    @Test
    fun `parses brightness dnd rotation timeout dark mode and panel toggles`() {
        assertEquals(ParsedCommand.Brightness(BrightnessAction.SET_PERCENT, 80), CommandParser.parse("brightness 80%"))
        assertEquals(ParsedCommand.Brightness(BrightnessAction.AUTO), CommandParser.parse("auto brightness"))
        assertEquals(ParsedCommand.DoNotDisturb(true), CommandParser.parse("turn on do not disturb"))
        assertEquals(ParsedCommand.DoNotDisturb(false), CommandParser.parse("dnd off"))
        assertEquals(ParsedCommand.PanelToggle(PanelToggleTarget.WIFI, true), CommandParser.parse("wifi on"))
        assertEquals(ParsedCommand.PanelToggle(PanelToggleTarget.BLUETOOTH, false), CommandParser.parse("turn off bluetooth"))
        assertEquals(ParsedCommand.PanelToggle(PanelToggleTarget.MOBILE_DATA, true), CommandParser.parse("mobile data on"))
        assertEquals(ParsedCommand.PanelToggle(PanelToggleTarget.HOTSPOT, false), CommandParser.parse("hotspot off"))
        assertEquals(ParsedCommand.PanelToggle(PanelToggleTarget.LOCATION, true), CommandParser.parse("gps on"))
        assertEquals(ParsedCommand.RotationLock(true), CommandParser.parse("lock rotation"))
        assertEquals(ParsedCommand.ScreenTimeout(120), CommandParser.parse("screen timeout 2 minutes"))
        assertEquals(ParsedCommand.DarkMode(true), CommandParser.parse("turn on dark mode"))
    }

    @Test
    fun `parses status queries`() {
        assertEquals(ParsedCommand.StatusQuery(StatusQueryType.BATTERY), CommandParser.parse("how much battery"))
        assertEquals(ParsedCommand.StatusQuery(StatusQueryType.WIFI), CommandParser.parse("is wifi on?"))
        assertEquals(ParsedCommand.StatusQuery(StatusQueryType.TIME), CommandParser.parse("what time is it"))
        assertEquals(ParsedCommand.StatusQuery(StatusQueryType.STORAGE), CommandParser.parse("storage left"))
    }

    @Test
    fun `parses Telugu and Tenglish commands from dictionary`() {
        assertEquals(ParsedCommand.CallContact("amma"), CommandParser.parse("అమ్మకు కాల్ చేయి"))
        assertEquals(ParsedCommand.CallContact("amma"), CommandParser.parse("amma ki call cheyyi"))
        assertEquals(ParsedCommand.Flashlight(true), CommandParser.parse("టార్చ్ ఆన్ చెయ్యి"))
        assertEquals(ParsedCommand.Flashlight(true), CommandParser.parse("torch veyyi"))
        assertEquals(ParsedCommand.Volume(VolumeAction.UP), CommandParser.parse("వాల్యూమ్ పెంచు"))
        assertEquals(ParsedCommand.Volume(VolumeAction.UP), CommandParser.parse("volume penchu"))
        assertEquals(ParsedCommand.OpenApp("youtube"), CommandParser.parse("యూట్యూబ్ ఓపెన్ చెయ్యి"))
        assertEquals(ParsedCommand.SetAlarm(6, 0), CommandParser.parse("6 గంటలకు అలారం పెట్టు"))
        assertEquals(ParsedCommand.SetAlarm(6, 0), CommandParser.parse("ఆరు గంటలకు అలారం పెట్టు"))
        assertEquals(ParsedCommand.SetAlarm(7, 0), CommandParser.parse("౭ గంటలకు అలారం పెట్టు"))
        assertEquals(
            ParsedCommand.SendWhatsApp("ravi", "హాయ్"),
            CommandParser.parse("రవికి వాట్సాప్ లో హాయ్ పంపు")
        )
        assertEquals("te", TeluguNormalizer.detectCommandLanguage("amma ki call cheyyi", "auto"))
        assertEquals("te", TeluguNormalizer.detectCommandLanguage("టార్చ్ ఆన్ చెయ్యి", "auto"))
        assertEquals("en", TeluguNormalizer.detectCommandLanguage("open youtube", "auto"))
    }

    @Test
    fun `parses Phase 5_3 message commands and filters OTP or banking notifications`() {
        assertEquals(ParsedCommand.ReadMessages(null), CommandParser.parse("read my new messages"))
        assertEquals(ParsedCommand.ReadMessages("Ravi"), CommandParser.parse("read Ravi's message"))
        assertEquals(ParsedCommand.ReadMessages("amma"), CommandParser.parse("any messages from amma"))
        assertEquals(ParsedCommand.WhoMessaged, CommandParser.parse("who messaged me"))
        assertEquals(ParsedCommand.ReplyMessage("Ravi", "okay"), CommandParser.parse("reply okay to Ravi"))
        assertEquals(ParsedCommand.ReplyMessage(null, "I'm coming"), CommandParser.parse("reply I'm coming"))
        assertEquals(ParsedCommand.ReplyMessage("Ravi", "I'll call later"), CommandParser.parse("tell Ravi I'll call later"))
        assertEquals(ParsedCommand.ReplyMessage("ravi", "okay"), CommandParser.parse("ravi ki okay ani reply cheyyi"))
        assertEquals(ParsedCommand.SummarizeMessages, CommandParser.parse("summarize my messages"))
        assertEquals(ParsedCommand.ClearMessageMemory, CommandParser.parse("clear message memory"))
        assertEquals(ParsedCommand.MarkMessagesRead, CommandParser.parse("mark as read"))
        assertEquals(ParsedCommand.PauseKriya, CommandParser.parse("pause kriya"))
        assertEquals(ParsedCommand.ResumeKriya, CommandParser.parse("resume kriya"))

        ConversationContext.update("call Ravi", ParsedCommand.CallContact("Ravi"))
        assertEquals("whatsapp Ravi I'm late", ConversationContext.resolveFollowUp("message him I'm late"))
        assertEquals("volume up", ConversationContext.resolveFollowUp("a bit louder"))
        ConversationContext.update("search lo-fi on youtube", ParsedCommand.Unknown("search lo-fi on youtube"))
        assertEquals("search lo-fi on Spotify", ConversationContext.resolveFollowUp("do the same on Spotify"))
        ConversationContext.clear()

        assertTrue(com.pavan.kriya.messages.MessageMemoryStore.isSensitiveOrOtp("com.google.android.apps.nbu.paisa.user", "GPay", "Paid 100"))
        assertTrue(com.pavan.kriya.messages.MessageMemoryStore.isSensitiveOrOtp("com.google.android.apps.messaging", "HDFC Bank", "Your OTP is 482910"))
        assertTrue(!com.pavan.kriya.messages.MessageMemoryStore.isSensitiveOrOtp("com.whatsapp", "Ravi", "Hey, coming for lunch?"))
    }
}

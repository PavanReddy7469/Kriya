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
}

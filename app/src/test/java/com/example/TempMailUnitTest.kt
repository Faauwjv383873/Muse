package com.example

import com.example.network.HttpInspectorStore
import com.example.network.tempmail.TempMailCryptoAndOtp
import com.example.network.tempmail.TempMailRepository
import okio.ByteString.Companion.decodeBase64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TempMailUnitTest {

  @Test
  fun `md5Hex and popularEmailHash normalize email and compute exact digest`() {
    assertEquals(
      "0bc83cb571cd1c50ba6f3e8a78ef1346",
      TempMailCryptoAndOtp.popularEmailHash(" MyEmailAddress@example.com "),
    )
    assertEquals(
      TempMailCryptoAndOtp.md5Hex("test@gmail.com"),
      TempMailCryptoAndOtp.popularEmailHash("TEST@GMAIL.COM"),
    )
    assertEquals(
      "https://www.gravatar.com/avatar/0bc83cb571cd1c50ba6f3e8a78ef1346?d=mp&s=96",
      TempMailCryptoAndOtp.gravatarUrl("MyEmailAddress@example.com"),
    )
  }

  @Test
  fun `encodePopularParams performs base64, bijective substitution, and string reversal`() {
    val email = "alex.dev@gmail.com"
    val encoded = TempMailCryptoAndOtp.encodePopularParams(email)

    // Reverse back -> undo substitutions (b<->5, 4<->*, z<->B, s<->q) -> decode base64
    val unreversed = encoded.reversed()
    val restoredB64 =
      buildString(unreversed.length) {
        for (ch in unreversed) {
          append(
            when (ch) {
              'b' -> '5'
              '5' -> 'b'
              '4' -> '*'
              '*' -> '4'
              'z' -> 'B'
              'B' -> 'z'
              's' -> 'q'
              'q' -> 's'
              else -> ch
            }
          )
        }
      }
    val decodedJson = restoredB64.decodeBase64()?.utf8()
    assertEquals("""{"email":"alex.dev@gmail.com"}""", decodedJson)
  }

  @Test
  fun `generateGmailDotVariant produces unique dotted variants without altering base characters`() {
    val first = TempMailCryptoAndOtp.generateGmailDotVariant("johndoe@gmail.com")
    assertTrue(first.endsWith("@gmail.com"))
    assertTrue(first.contains("."))
    assertEquals("johndoe", first.substringBefore("@").replace(".", ""))

    val second = TempMailCryptoAndOtp.generateGmailDotVariant("johndoe@gmail.com", setOf(first))
    assertNotEquals(first, second)
    assertEquals("johndoe", second.substringBefore("@").replace(".", ""))
  }

  @Test
  fun `parseSenderAddress and stripHtmlToPlainText handle RFC headers and HTML markup`() {
    val (name1, email1) = TempMailCryptoAndOtp.parseSenderAddress(""""Muse Support" <no-reply@muse.ai>""")
    assertEquals("Muse Support", name1)
    assertEquals("no-reply@muse.ai", email1)

    val (name2, email2) = TempMailCryptoAndOtp.parseSenderAddress("verify@accounts.example.com")
    assertEquals("verify", name2)
    assertEquals("verify@accounts.example.com", email2)

    val plain = TempMailCryptoAndOtp.stripHtmlToPlainText(
      "<style>.x{color:red;}</style><p>Hello&nbsp;<b>Alex</b>,<br/>Your OTP is <code>482910</code>.</p>"
    )
    assertTrue(plain.contains("Hello Alex"))
    assertTrue(plain.contains("Your OTP is 482910"))
  }

  @Test
  fun `extractOtpCode handles contextual, reverse contextual, alphanumeric, subject fallback, and year filter`() {
    // Contextual numeric
    assertEquals(
      "492817",
      TempMailCryptoAndOtp.extractOtpCode(
        subject = "Verify your email",
        bodyPreview = "",
        bodyHtml = "<p>Your verification code is: <strong>492817</strong></p>",
      ),
    )

    // Reverse contextual numeric
    assertEquals(
      "731059",
      TempMailCryptoAndOtp.extractOtpCode(
        subject = "Security check",
        bodyPreview = "731059 is your login passcode.",
        bodyHtml = "",
      ),
    )

    // Alphanumeric near keyword
    assertEquals(
      "AB49C2",
      TempMailCryptoAndOtp.extractOtpCode(
        subject = "Account verification",
        bodyPreview = "Use verification code: AB49C2 within 10 minutes.",
        bodyHtml = "",
      ),
    )

    // Subject standalone 6-digit fallback
    assertEquals(
      "882104",
      TempMailCryptoAndOtp.extractOtpCode(
        subject = "882104 — Confirm your address",
        bodyPreview = "Copyright 2026 Example Inc.",
        bodyHtml = "",
      ),
    )

    // Does not falsely treat standalone 4-digit year in subject as OTP
    assertNull(
      TempMailCryptoAndOtp.extractOtpCode(
        subject = "Annual recap 2026 newsletter",
        bodyPreview = "Thanks for subscribing to our monthly updates.",
        bodyHtml = "",
      ),
    )
  }

  @Test
  fun `TempMailRepository parses messages array and envelope objects with extracted OTP`() {
    val repo = TempMailRepository(HttpInspectorStore())

    val mob2Json =
      """
      {
        "messages": [
          {
            "_id": "msg_101",
            "from": "Muse Security <security@muse.ai>",
            "subject": "Confirm your email",
            "bodyPreview": "Your verification code is 583920",
            "receivedAt": 1733350000,
            "attachmentsCount": 0
          }
        ]
      }
      """.trimIndent()
    val parsedMob2 = repo.parseMessagesFromJson(mob2Json, "demo@temp-mail.org")
    assertEquals(1, parsedMob2.size)
    assertEquals("msg_101", parsedMob2[0].id)
    assertEquals("Muse Security", parsedMob2[0].fromName)
    assertEquals("security@muse.ai", parsedMob2[0].fromEmail)
    assertEquals("583920", parsedMob2[0].extractedOtp)

    val domainJson =
      """
      [
        {
          "id": "io_99",
          "from": "noreply@auth.example.org",
          "subject": "Login confirmation",
          "body_html": "<div><p>914208 is your security code.</p></div>",
          "created_at": "2026-12-05T10:15:30Z",
          "attachments": [{"id": "att1", "filename": "receipt.pdf", "size": 1024}]
        }
      ]
      """.trimIndent()
    val parsedDomain = repo.parseMessagesFromJson(domainJson, "alex@custom.io")
    assertEquals(1, parsedDomain.size)
    assertEquals("io_99", parsedDomain[0].id)
    assertEquals("914208", parsedDomain[0].extractedOtp)
    assertEquals(1, parsedDomain[0].attachmentsCount)
    assertTrue(parsedDomain[0].isFullBodyLoaded)
  }
}

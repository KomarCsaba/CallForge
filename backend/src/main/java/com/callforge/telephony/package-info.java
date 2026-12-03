/**
 * Cloud calling through Twilio Programmable Voice: the browser gets a short-lived access token and places
 * the call with the Voice SDK; Twilio asks {@code /api/v1/public/webhooks/twilio/voice} what to do and is
 * told to dial the number of the CallForge call it names, nothing else. Webhooks are verified with the
 * {@code X-Twilio-Signature}. Without Twilio credentials cloud calling is not offered.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Cloud calling")
package com.callforge.telephony;

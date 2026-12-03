/**
 * E-mail: personal sales e-mail from the lead card through each user's own Gmail or Outlook account
 * (OAuth 2.0), templates, scheduled follow-ups, history per lead and reply detection. Follow-ups stop
 * on their own when the lead replies or is marked do-not-contact. Providers sit behind
 * {@link com.callforge.email.MailProvider}; a provider without credentials is simply unavailable.
 */
@org.springframework.modulith.ApplicationModule(displayName = "E-mail")
package com.callforge.email;

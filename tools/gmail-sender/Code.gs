/**
 * StickerDock sign-in codes and answers to reports, sent from this Google account's own Gmail.
 *
 * Supabase's database (public.send_auth_email, public.send_report_mails) posts { payload, sig } here. Only a payload signed with our key is
 * sent, once, and only within five minutes, so knowing this web address is not enough to send email. The one Google
 * permission this needs is "Send email as you": it cannot read the mailbox.
 *
 * The key is not in this code. `tools/gmail-sender/setup.py connect` sends it once, right after deploying, and it is
 * kept in this project's script properties. Once a key is set, no request can read or replace it.
 */

function doPost(e) {
  try {
    return reply(handle(e.postData.contents, new Date().getTime() / 1000));
  } catch (err) {
    return reply({ ok: false, error: 'failed' });
  }
}

function handle(body, now) {
  var request = JSON.parse(body);
  if (typeof request.claim === 'string') return claim(request.claim);
  if (typeof request.payload !== 'string' || !same(sign(request.payload), String(request.sig))) {
    return { ok: false, error: 'signature' };
  }
  var mail = JSON.parse(request.payload);
  if (!(Math.abs(now - mail.at) <= 300)) return { ok: false, error: 'expired' };
  if (mail.ping === true) return { ok: true, left: MailApp.getRemainingDailyQuota() };
  var about = mail.report ? { received: 'We have your report', answer: 'Your report: our answer', down: 'Your report: not shown for now' }[mail.report] : null;
  var fits = mail.report
    ? about && /^SD-[A-Z2-9]{5}$/.test(mail.ticket) && typeof mail.text === 'string' && mail.text.length > 0 && mail.text.length <= 1500
    : /^[0-9]{6,10}$/.test(mail.code);
  if (!fits || !/^[^\s@,;<>"]+@[^\s@,;<>"]+\.[^\s@,;<>"]+$/.test(mail.to)) {
    return { ok: false, error: 'content' };
  }
  var lock = LockService.getScriptLock();
  lock.waitLock(10000);
  try {
    var seen = CacheService.getScriptCache();
    if (!mail.id || seen.get(mail.id)) return { ok: false, error: 'repeated' };
    seen.put(mail.id, '1', 900);
  } finally {
    lock.releaseLock();
  }
  if (mail.report) {
    // Plain text only, so nothing in an answer can turn into a link or a picture.
    MailApp.sendEmail({ to: mail.to, name: 'StickerDock', subject: about + ' (' + mail.ticket + ')',
      body: mail.text + '\n\nYour report number: ' + mail.ticket + '\nYou get this because you left your address with a report in StickerDock.' });
    return { ok: true };
  }
  MailApp.sendEmail({
    to: mail.to,
    name: 'StickerDock',
    subject: 'Your StickerDock sign-in code',
    body: 'Your StickerDock sign-in code is ' + mail.code + '\n\nIt works once and expires soon. '
      + 'If you did not ask for it, ignore this email.',
    htmlBody: '<h2>Your StickerDock code</h2><p>Enter this code to sign in:</p>'
      + '<p style="font-size:28px;font-weight:bold;letter-spacing:4px">' + mail.code + '</p>'
      + '<p>It works once and expires soon. If you did not ask for it, ignore this email.</p>'
  });
  return { ok: true };
}

function claim(key) {
  var lock = LockService.getScriptLock();
  lock.waitLock(10000);
  try {
    var kept = PropertiesService.getScriptProperties();
    if (kept.getProperty('KEY')) return { ok: false, error: 'claimed' };
    if (!/^[0-9a-f]{64}$/.test(key)) return { ok: false, error: 'key' };
    kept.setProperty('KEY', key);
    return { ok: true };
  } finally {
    lock.releaseLock();
  }
}

/** Run this once in the editor: Google asks for the "Send email as you" permission. It sends nothing. */
function authorise() {
  Logger.log('Emails left today: ' + MailApp.getRemainingDailyQuota());
}

function sign(text) {
  var key = PropertiesService.getScriptProperties().getProperty('KEY');
  if (!key) throw new Error('no key yet');
  return Utilities.computeHmacSha256Signature(text, key, Utilities.Charset.UTF_8)
    .map(function (b) { return ('0' + (b & 255).toString(16)).slice(-2); }).join('');
}

function same(a, b) {
  if (a.length !== b.length) return false;
  var diff = 0;
  for (var i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

function reply(result) {
  return ContentService.createTextOutput(JSON.stringify(result)).setMimeType(ContentService.MimeType.JSON);
}

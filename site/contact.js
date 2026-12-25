// Takedown / contact email for the storefront (index, terms, privacy and support pages).
//
// THIS IS THE ONE PLACE TO SET IT. Put a real, monitored mailbox between the quotes, e.g. "takedowns@<your-domain>".
// While it is empty, no address is shown anywhere: every contact spot tells people to use the Report button in the
// app instead (reports reach the admin's Reports page, and enough of them hide an item automatically). The Report
// buttons on the website itself (index.html) work with or without an address.
const TAKEDOWN_EMAIL = "";

(function () {
  const email = /^[^\s@<>"'&?]+@[^\s@<>"'&?]+\.[^\s@<>"'&?]+$/.test(TAKEDOWN_EMAIL.trim()) ? TAKEDOWN_EMAIL.trim() : "";
  const mailto = (subject, body) => email
    ? "mailto:" + email + "?subject=" + encodeURIComponent(subject || "Takedown request")
      + (body ? "&body=" + encodeURIComponent(body) : "")
    : "";
  window.StickerDockContact = Object.freeze({ email, mailto });

  // Elements marked data-contact hold the in-app fallback text; with an address set they show a mail link first.
  function fill() {
    if (!email) return;
    for (const el of document.querySelectorAll("[data-contact]")) {
      const link = document.createElement("a");
      link.href = mailto(el.getAttribute("data-subject") || "Takedown request");
      link.className = "mono";
      link.textContent = email;
      el.replaceChildren(link, document.createTextNode(" — or use the Report button in the app."));
    }
  }
  if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", fill);
  else fill();
})();

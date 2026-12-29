/*
 * Connects an <auth-commons-principal-search> to the textarea next to it, which holds the choice for the form, one per
 * line. See the principalsField tag, which renders both.
 *
 * ES5, like principal-search.js; the textarea stays visible when custom elements are not supported.
 */
Behaviour.specify(".auth-commons-principals-field", "auth-commons-principals-field", 0, function (field) {
  "use strict";
  if (!window.customElements || field.dataset.connected) {
    return;
  }
  field.dataset.connected = "true";
  var search = field.querySelector("auth-commons-principal-search");
  var textarea = field.querySelector("textarea");
  var sidsOnly = field.dataset.sidsOnly === "true";

  function update() {
    var lines = search.selectedPrincipals.map(function (principal) {
      return sidsOnly ? principal.sid : principal.type + ":" + principal.sid;
    });
    var value = lines.join("\n");
    if (value !== textarea.value) {
      textarea.value = value;
      // Validates the new value
      textarea.dispatchEvent(new Event("change", { bubbles: true }));
    }
  }

  window.customElements.whenDefined("auth-commons-principal-search").then(function () {
    window.customElements.upgrade(search);
    search.selectedPrincipals = JSON.parse(field.dataset.principals);
    textarea.classList.add("jenkins-hidden");
    search.addEventListener("change", function (event) {
      // Not the one of the text input
      if (event.target === search) {
        update();
      }
    });

    var form = field.closest("form");
    if (form) {
      // Capturing, so it runs before the form's own submit handler, and before the click handler of Apply, which
      // sends the form without a submit event
      form.addEventListener("submit", holdUnchosenText, true);
      form.addEventListener(
        "click",
        function (event) {
          if (event.target.closest && event.target.closest(".apply-button")) {
            holdUnchosenText(event);
          }
        },
        true,
      );
    }
  });

  /*
   * Text typed but not chosen is not in the textarea, so saving would silently drop it. Instead, the form is not sent
   * and the suggestions for the text are shown, which say what it can be added as. A field that is hidden, such as one
   * of an audience type not chosen, is not sent and does not hold the form.
   */
  function holdUnchosenText(event) {
    if (search.pendingText === "" || field.getClientRects().length === 0) {
      return;
    }
    event.preventDefault();
    event.stopImmediatePropagation();
    search.focus();
    search.showSuggestions();
  }
});

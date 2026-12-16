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
    // Text that was not chosen from the list is kept, so that it is validated rather than lost
    if (search.pendingText) {
      lines.push(search.pendingText);
    }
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
    search.addEventListener("focusout", update);
  });
});

/*
 * Connects an <auth-commons-principal-search> to the textarea next to it, which holds the chosen users and groups as
 * lines of "USER:sid" or "GROUP:sid" for the form, inside an element with the class auth-commons-principals-field.
 * Its data-principals attribute has the ones chosen to begin with.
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
  window.customElements.whenDefined("auth-commons-principal-search").then(function () {
    window.customElements.upgrade(search);
    search.selectedPrincipals = JSON.parse(field.dataset.principals);
    textarea.classList.add("jenkins-hidden");
    search.addEventListener("change", function (event) {
      // Not the one of the text input, for text that is not chosen yet
      if (event.target !== search) {
        return;
      }
      textarea.value = search.selectedPrincipals
        .map(function (principal) {
          return principal.type + ":" + principal.sid;
        })
        .join("\n");
      // Validates the new value
      textarea.dispatchEvent(new Event("change", { bubbles: true }));
    });
  });
});

// Variante « En cours » du bouton (design system) : un seul envoi du formulaire de connexion.
(function () {
  var form = document.getElementById("formulaire-connexion");
  if (!form) {
    return;
  }
  var bouton = document.getElementById("bouton-connexion");
  form.addEventListener("submit", function (event) {
    if (form.dataset.envoye === "1") {
      event.preventDefault();
      return;
    }
    form.dataset.envoye = "1";
    bouton.setAttribute("aria-disabled", "true");
    bouton.textContent = "Connexion en cours…";
  });
})();

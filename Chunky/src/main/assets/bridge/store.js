// Mozilla's add-on store hands themes to the engine, which refuses them on Android. So on a theme's page its button
// is only the link that it also is, and the app, which can read themes itself, gets the file.
addEventListener('click', function (e) {
  var link = e.target.closest && e.target.closest('a[href*=".xpi"]');
  if (link && document.querySelector('.Addon-statictheme')) e.stopImmediatePropagation();
}, true);

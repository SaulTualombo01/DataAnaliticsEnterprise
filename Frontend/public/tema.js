/* Se ejecuta antes de pintar la página para que el modo oscuro no empiece con un destello claro.
   La elección se cambia en src/shared/tema.tsx. */
(function () {
  var elegido = null;
  try { elegido = localStorage.getItem('tema'); } catch { /* Sin almacenamiento se usa el modo del equipo. */ }
  var oscuro = elegido ? elegido === 'oscuro' : matchMedia('(prefers-color-scheme: dark)').matches;
  document.documentElement.classList.toggle('dark', oscuro);
})();

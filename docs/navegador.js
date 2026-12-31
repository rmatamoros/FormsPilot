// Muestra en el panel el objeto elegido en el árbol. Sin JavaScript queda visible el primero.
const botones = document.querySelectorAll(".arbol button");
for (const boton of botones) {
  boton.addEventListener("click", () => {
    for (const otro of botones) {
      const elegido = otro === boton;
      otro.setAttribute("aria-pressed", elegido);
      document.getElementById(otro.getAttribute("aria-controls")).hidden = !elegido;
    }
  });
}

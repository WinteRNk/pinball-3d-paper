# Verificación de Neon Pinball 3D 2.0.1

- **22 pruebas automatizadas aprobadas** con Java 25. Cubren rebotes, colisiones a alta velocidad, controles y retorno de las palancas, caída con los dos botones pulsados, los cinco saques salvables, luces, jackpot, tope de bolas extra, revancha y la pérdida de una sola bola si se atasca.
- Compilación directa con ECJ 3.44.0 contra la API oficial `26.2.build.135-stable`. El proyecto incluye Maven para recompilar.
- En una verificación posterior con Paper 26.2 (build 135) se comprobó que la máquina se crea y que sus entidades se retiran al desmontarla. Quedan pendientes una partida completa con clientes conectados, el rendimiento en juego y la respuesta de las palancas con latencia real.

## Prueba de aceptación en un servidor de ensayo

1. Entra con una cuenta de operador y coloca dos mesas en posiciones separadas, mirando en ejes distintos. Comprueba que no se puedan superponer.
2. Entra con dos clientes vanilla. La cuenta sin OP debe poder iniciar con clic derecho, usar ambas palancas, intercambiar manos para la derecha, lanzar al agacharse y jugar la siguiente partida.
3. Completa las luces, comprueba ambos premios de bola extra y juega hasta el final. Haz que otro jugador intente usar una mesa ocupada y luego juegue en la otra.
4. Durante una partida prueba la desconexión y el cambio de mundo. Aleja a todos, vuelve a cargar la zona y comprueba que haya una sola copia de cada mesa. Reinicia el servidor y repite. Quita una mesa con su ID y confirma que siga retirada después del siguiente reinicio.
5. Compara el tiempo por tick con mesas ociosas y partidas activas. Prueba el clic derecho con mano vacía sobre el tablero y F con distintas latencias.

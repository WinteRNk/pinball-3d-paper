# Neon Pinball 3D 2.0.1

[Descargar JAR para Paper](downloads/Pinball3D-Paper-26.2-2.0.1.jar?raw=true)

Plugin para servidores **Paper 26.2, build 135, con Java 25**. Los jugadores pueden entrar con Minecraft Java vanilla. [Paper](https://docs.papermc.io/paper/getting-started/) · [Referencia de la API](https://jd.papermc.io/paper/26.2/)

## Instalación y primera partida

1. Con el servidor detenido, coloca `Pinball3D-Paper-26.2-2.0.1.jar` en `plugins/`. Si actualizas desde Pinball3D anterior, reemplaza el JAR y conserva `plugins/Pinball3D/`.
2. Entra como operador, párate ante un suelo de bloques completos con **unos 4 × 6 bloques libres y 3 de altura**, mira hacia donde irá el tablero y usa `/pinball create`.
3. Acércate al extremo bajo de la máquina y haz **clic derecho sobre el tablero**. También puedes usar `/pinball play`.
4. **Agáchate** para lanzar. **Clic izquierdo** mueve la palanca izquierda. **Clic derecho apuntando al tablero** mueve la derecha. La tecla de intercambiar manos, **F** por defecto, activa esa misma palanca.
5. Puedes jugar otra partida tras el anuncio del total. Para salir antes, usa `/pinball stop` o aléjate del frente.

| Comando | Uso |
| --- | --- |
| `/pinball create` | Coloca una máquina. Requiere `pinball.admin`. |
| `/pinball remove [id]` | Retira la máquina más cercana o la del ID dado. Requiere `pinball.admin`. |
| `/pinball play` | Inicia una partida en la máquina que tienes enfrente. |
| `/pinball stop` | Termina tu partida. |
| `/pinball help` | Muestra la ayuda. |

`pinball.play` está habilitado para todos por defecto. Se admite un jugador por mesa y varias mesas independientes. El clic de inicio funciona para jugadores sin permisos administrativos. Las mesas se guardan en `tables.yml`. Las partidas y los puntos se reinician al terminar.

## Reglas

- **Cinco bolas iniciales** con cinco ángulos de saque alternados. Las palancas dejan una abertura central y empujan la bola según el punto de contacto.
- Tres bumpers, dos rieles diagonales, dos postes y tres luces de objetivo.
- Cada luz da **250 puntos**. Completar las tres reinicia el circuito y da **1,000 puntos extra**, además de **una bola extra** en los primeros dos jackpots de cada partida. Con los valores iniciales hay un máximo de **siete bolas**.
- El marcador y la marquesina están delante del panel trasero. La barra de acción muestra puntos, bolas y luces.

## Configuración y compilación

Los cambios en `config.yml` se aplican al reiniciar. Una actualización conserva los valores anteriores. Para adoptar el balance de esta edición en una instalación ya configurada, ajusta `game.balls: 5` y `physics.gravity: 2.8`. Los cinco saques se verificaron con los valores de fábrica de esta edición.

La simulación usa 20 subpasos por tick. `display.update-interval` ajusta solo la frecuencia visual (1–3 ticks). El servidor recibe pulsos de palanca mediante los eventos de Minecraft vanilla. La tecla F sirve cuando el clic derecho se hace al aire con la mano vacía. La velocidad de la simulación depende de los TPS.

Con JDK 25 y Maven 3.9+, ejecuta `mvn clean package`. El resultado es `target/Pinball3D-2.0.1.jar`. `mvn test` ejecuta las pruebas. La dependencia de Paper es proporcionada por el servidor. Consulta `PRUEBAS.md` para la validación de la entrega.

# Speed Glitch (Fabric, Minecraft 1.21.11, Java 21)

- /speedglitch <player> (operators): toggles the glitch on that player.
- A glitched player gains walking speed slowly the longer they keep walking: 1 minute 30 seconds of walking
  reaches full speed (+100%, double walking speed).
- Standing still for 5 seconds throws all the momentum away. Shorter stops keep it (but it does not grow).
- No particles and no effect icon (it is an attribute modifier, not a potion effect).
- The list of glitched players is saved in config/speedglitch.json.
- To change the times or the top speed, edit the constants at the top of SpeedGlitch.java.

package com.speedglitch;

import net.fabricmc.api.ModInitializer;

public class SpeedGlitchMod implements ModInitializer {
    public static final String MOD_ID = "speedglitch";

    @Override
    public void onInitialize() {
        SpeedGlitch.register();
    }
}

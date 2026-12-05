package com.m13.finderskeepers.theme;

import com.m13.finderskeepers.model.ModelSpec;
import com.m13.finderskeepers.reward.RewardTable;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

/** The theme files shipped in the jar must load without problems. */
class BundledThemesTest {

    private static YamlConfiguration load(String path) {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(
                Objects.requireNonNull(BundledThemesTest.class.getResourceAsStream("/" + path), path), StandardCharsets.UTF_8));
    }

    @ParameterizedTest
    @ValueSource(strings = {"christmas", "easter", "halloween", "lunar-new-year"})
    void loadsCleanly(String id) {
        YamlConfiguration theme = load("themes/" + id + "/theme.yml");
        RewardTable rewards = RewardTable.parse(load("themes/" + id + "/rewards.yml"));
        assertEquals(java.util.List.of(), rewards.problems(), id + " rewards problems");
        assertFalse(rewards.entries().isEmpty());

        ConfigurationSection sch = theme.getConfigurationSection("schedule");
        assertNotNull(sch);
        assertDoesNotThrow(() -> new Schedule(sch.getBoolean("enabled"), sch.getString("start"), sch.getString("end"),
                sch.getStringList("windows")));

        ConfigurationSection tiers = theme.getConfigurationSection("tiers");
        assertNotNull(tiers);
        for (String tier : tiers.getKeys(false)) {
            assertTrue(rewards.hasOddsFor(tier), id + ": no odds row for tier " + tier);
            for (String m : tiers.getStringList(tier + ".models")) assertDoesNotThrow(() -> ModelSpec.parse(m), m);
        }
        assertDoesNotThrow(() -> ModelSpec.parse(theme.getString("opened-model")));
    }
}

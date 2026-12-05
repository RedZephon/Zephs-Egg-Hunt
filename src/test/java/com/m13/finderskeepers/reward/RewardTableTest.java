package com.m13.finderskeepers.reward;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class RewardTableTest {

    private static final String YAML = """
            rarities:
              common: {name: "Common"}
              rare: {name: "Rare"}
              legendary: {name: "Legendary", broadcast: true}
              mythic: {name: "Mythic"}
            odds:
              common: {common: 90, rare: 9, legendary: 1, mythic: 5}
              golden: {common: 10, rare: 50, legendary: 40}
            rewards:
              dirt: {rarity: common, weight: 3, item: dirt, amount: 1-4}
              stone: {rarity: common, weight: 1, item: stone}
              diamond: {rarity: rare, item: diamond}
              pet: {rarity: legendary, weight: 0.5, craftengine: "nexo:elf_pet"}
              cash: {rarity: legendary, weight: 1.5, money: 100}
              always: {guaranteed: true, xp: 5}
              broken: {rarity: common, item: dirt, xp: 3}
              nopayload: {rarity: common}
              unknownrarity: {rarity: epic, item: dirt}
            milestones:
              tens:
                every: 10
                rewards:
                  - item: diamond
                    amount: 2
              special:
                at: [25, 50]
                rewards:
                  - money: 1000
              bad: {rewards: []}
            """;

    private static RewardTable table() throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(YAML);
        return RewardTable.parse(y);
    }

    @Test
    void badEntriesAreReportedAndSkipped() throws Exception {
        RewardTable t = table();
        assertNull(t.find("broken"));
        assertNull(t.find("nopayload"));
        assertNull(t.find("unknownrarity"));
        assertEquals(6, t.entries().size());
        assertTrue(t.problems().stream().anyMatch(p -> p.contains("broken")));
        assertTrue(t.problems().stream().anyMatch(p -> p.contains("milestones.bad")));
    }

    @Test
    void raritiesWithoutRewardsAreDroppedAndOddsRenormalised() throws Exception {
        RewardTable t = table();
        Map<String, Double> c = t.rarityChances("common");
        assertFalse(c.containsKey("mythic"), "mythic has no rewards");
        assertEquals(0.90, c.get("common"), 1e-9);
        assertEquals(0.09, c.get("rare"), 1e-9);
        assertEquals(0.01, c.get("legendary"), 1e-9);
        assertEquals(1.0, c.values().stream().mapToDouble(Double::doubleValue).sum(), 1e-9);
    }

    @Test
    void tierWithoutOddsRowIsEven() throws Exception {
        Map<String, Double> c = table().rarityChances("nosuchtier");
        assertEquals(3, c.size());
        for (double v : c.values()) assertEquals(1.0 / 3, v, 1e-9);
    }

    @Test
    void entryChanceCombinesRarityAndWeight() throws Exception {
        RewardTable t = table();
        assertEquals(0.40 * 0.25, t.entryChance("golden", t.find("pet")), 1e-9);
        assertEquals(0.40 * 0.75, t.entryChance("golden", t.find("cash")), 1e-9);
        assertEquals(0.10 * 0.75, t.entryChance("golden", t.find("dirt")), 1e-9);
        assertEquals(0, t.entryChance("golden", t.find("always")), "guaranteed rewards aren't rolled");
    }

    @Test
    void rollGivesRollsPlusGuaranteedAndMatchesOdds() throws Exception {
        RewardTable t = table();
        Random r = new Random(42);
        Map<String, Integer> counts = new HashMap<>();
        int n = 200_000;
        for (int i = 0; i < n; i++) {
            List<RewardTable.Rolled> got = t.roll("golden", 1, r);
            assertEquals(2, got.size());
            assertEquals("always", got.get(1).entry().id());
            counts.merge(got.get(0).entry().id(), 1, Integer::sum);
        }
        assertEquals(0.10, counts.getOrDefault("pet", 0) / (double) n, 0.01);
        assertEquals(0.50, counts.getOrDefault("diamond", 0) / (double) n, 0.01);
        assertEquals(0.075, counts.getOrDefault("dirt", 0) / (double) n, 0.01);
    }

    @Test
    void milestones() throws Exception {
        RewardTable t = table();
        RewardTable.Milestone tens = t.milestones().get(0);
        RewardTable.Milestone special = t.milestones().get(1);
        assertTrue(tens.matches(10));
        assertTrue(tens.matches(50));
        assertFalse(tens.matches(0));
        assertFalse(tens.matches(25));
        assertTrue(special.matches(25));
        assertEquals(1, tens.rewards().size());
        assertEquals(RewardEntry.Kind.ITEM, tens.rewards().get(0).kind());
        assertEquals(2, tens.rewards().get(0).amount().min());
    }
}

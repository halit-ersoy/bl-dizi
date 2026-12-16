package com.ses.bldizi.model;

import java.util.List;

public record BadgeDefinition(
        String code,
        String name,
        String description,
        String category,
        String rarity,
        String icon,
        String colorHex,
        int targetValue,
        boolean secret,
        boolean special,
        int sortOrder,
        List<TierSpec> tiers,
        int baseXp
) {
    public record TierSpec(
            int tier,
            String title,
            String description,
            int targetValue,
            String colorHex,
            int xp
    ) {}

    public BadgeDefinition(
            String code,
            String name,
            String description,
            String category,
            String rarity,
            String icon,
            String colorHex,
            int targetValue,
            boolean secret,
            boolean special,
            int sortOrder) {
        this(code, name, description, category, rarity, icon, colorHex, targetValue,
                secret, special, sortOrder, List.of(), defaultXpForRarity(rarity));
    }

    public boolean isTiered() {
        return tiers != null && tiers.size() > 1;
    }

    public int maxTier() {
        return (tiers != null && !tiers.isEmpty()) ? tiers.size() : 1;
    }

    public int tierForValue(int currentValue) {
        if (!isTiered()) {
            return currentValue >= targetValue ? 1 : 0;
        }
        int achieved = 0;
        for (TierSpec t : tiers) {
            if (currentValue >= t.targetValue()) {
                achieved = Math.max(achieved, t.tier());
            }
        }
        return achieved;
    }

    public TierSpec specForTier(int tier) {
        if (tiers == null || tiers.isEmpty()) {
            return new TierSpec(1, name, description, targetValue, colorHex, Math.max(10, baseXp));
        }
        int clamped = Math.max(1, Math.min(tiers.size(), tier));
        return tiers.get(clamped - 1);
    }

    public int xpUpToTier(int tier) {
        if (tier <= 0) return 0;
        if (tiers == null || tiers.isEmpty()) {
            return Math.max(10, baseXp);
        }
        int sum = 0;
        for (TierSpec t : tiers) {
            if (t.tier() <= tier) {
                sum += t.xp();
            }
        }
        return sum;
    }

    private static int defaultXpForRarity(String rarity) {
        if (rarity == null) return 20;
        return switch (rarity.toUpperCase(java.util.Locale.ROOT)) {
            case "MYTHIC" -> 200;
            case "LEGENDARY" -> 120;
            case "EPIC" -> 60;
            case "RARE" -> 35;
            default -> 20;
        };
    }
}

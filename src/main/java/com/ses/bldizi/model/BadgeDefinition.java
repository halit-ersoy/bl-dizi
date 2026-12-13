package com.ses.bldizi.model;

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
        int sortOrder
) {
}

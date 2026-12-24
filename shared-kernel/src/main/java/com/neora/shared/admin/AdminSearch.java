package com.neora.shared.admin;

import java.text.Normalizer;
import java.util.Locale;

/** Literal, Vietnamese accent-insensitive search without installing a DB extension. */
public final class AdminSearch {
    private AdminSearch() {}

    public static String pattern(String keyword) {
        String value = keyword == null ? "" : keyword.trim();
        if (value.length() > 200) throw new IllegalArgumentException("Từ khóa tối đa 200 ký tự.");
        value = Normalizer.normalize(value.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").replace('đ', 'd');
        return "%" + value.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }

    /** expression must be a fixed application SQL expression, never request content. */
    public static String contains(String expression) {
        return "translate(lower(normalize(COALESCE(" + expression + ", ''), NFC)), 'àáảãạăằắẳẵặâầấẩẫậèéẻẽẹêềếểễệìíỉĩịòóỏõọôồốổỗộơờớởỡợùúủũụưừứửữựỳýỷỹỵđ', 'aaaaaaaaaaaaaaaaaeeeeeeeeeeeiiiiiooooooooooooooooouuuuuuuuuuuyyyyyd') LIKE ? ESCAPE '!'";
    }
}

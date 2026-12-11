package com.sobep.util;

import androidx.annotation.Nullable;

import com.sobep.data.local.entity.Ingredient;
import com.sobep.data.local.entity.Step;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tách đoạn chữ quét được (ML Kit) thành tên món, thời gian, khẩu phần, nguyên liệu, các bước nấu.
 * Đọc từng dòng, nhớ đang ở phần nào; so khớp trên chuỗi không dấu nên ML Kit đọc sai dấu vẫn nhận ra.
 */
public final class RecipeTextParser {

    public static final class Result {
        public String name = "";
        public int cookTimeMinutes;
        public int servings;
        public final List<Ingredient> ingredients = new ArrayList<>();
        public final List<Step> steps = new ArrayList<>();
        // Các dòng không xếp được vào đâu (vd lời giới thiệu món) → đưa vào ô Ghi chú
        public final List<String> otherLines = new ArrayList<>();
    }

    private enum Section { NONE, INGREDIENTS, STEPS }

    private enum Marker { NONE, BULLET, NUMBERED }

    private static final String[] INGREDIENT_HEADERS = {"nguyen lieu", "thanh phan", "chuan bi"};
    private static final String[] STEP_HEADERS = {
            "cach lam", "cach nau", "cach che bien", "che bien", "cac buoc", "thuc hien", "huong dan", "so che"};
    private static final String[] INFO_PREFIXES = {"thoi gian", "khau phan", "so nguoi", "so phan an", "phan an"};

    // Cụm dài đặt TRƯỚC cụm ngắn: "muong canh" phải thử trước "muong"
    private static final String[] UNITS = {
            "muong canh", "muong ca phe", "muong cafe", "thia canh", "thia ca phe", "thia cafe",
            "muong", "thia", "kilogram", "kg", "gram", "gr", "mg", "g", "lit", "ml", "l",
            "chen", "bat", "coc", "ly", "qua", "trai", "cu", "tep", "nhanh", "bo", "la",
            "mieng", "con", "cay", "goi", "hop", "lon", "khuc", "lat", "tsp", "tbsp"};

    private static final String QTY =
            "(\\d+\\s+\\d+/\\d+|\\d+/\\d+|\\d+(?:[.,]\\d+)?)(?:\\s*[-–]\\s*\\d+(?:[.,]\\d+)?)?";
    private static final Pattern LEADING_QTY = Pattern.compile("^" + QTY + "\\s*");
    private static final Pattern TRAILING_QTY =
            Pattern.compile("^(.+?)[\\s:,\\-–]+" + QTY + "\\s*([a-z ]*?)\\s*\\.?$");
    private static final Pattern TO_TASTE =
            Pattern.compile("[\\s,:\\-–]*(?:vua an|tuy thich|tuy y|tuy khau vi)\\s*\\.?$");

    private static final Pattern BULLET = Pattern.compile("^[-–—•*+·●○▪►]+\\s*");
    // Không nhận "1.5 kg" (số thập phân)
    private static final Pattern NUMBERED = Pattern.compile("^\\d{1,2}\\s*[.)](?:\\s+|(?=\\p{L}))");
    private static final Pattern STEP_WORD = Pattern.compile("^(?:buoc|b)\\s*\\d{1,2}\\s*[:.)\\-–]?\\s*");
    private static final Pattern HEADER_PREFIX = Pattern.compile("^(?:[ivx]{1,4}|[a-e]|\\d{1,2})\\s*[.)/\\-]\\s*");
    private static final Pattern NAME_PREFIX = Pattern.compile("^(?:ten mon(?: an)?|mon an|mon|cong thuc)\\s*:\\s*");

    private static final Pattern HOURS = Pattern.compile(
            "(\\d+(?:[.,]\\d+)?)(?:\\s*[-–]\\s*\\d+(?:[.,]\\d+)?)?\\s*(?:gio|tieng|h)(?![a-z])"
                    + "(?:\\s*(\\d{1,2})(?!\\d)(?!\\s*(?:phut|p)(?![a-z])))?");
    private static final Pattern MINUTES = Pattern.compile("(\\d+)(?:\\s*[-–]\\s*\\d+)?\\s*(?:phut|p)(?![a-z])");
    private static final Pattern SERVINGS = Pattern.compile("(\\d+)(?:\\s*[-–]\\s*\\d+)?\\s*(?:nguoi|phan)(?![a-z])");
    private static final Pattern SERVINGS_AFTER_LABEL = Pattern.compile("khau phan\\s*:?\\s*(\\d+)");
    private static final Pattern SERVINGS_LINE =
            Pattern.compile("^(?:cho\\s+)?\\d+(?:\\s*[-–]\\s*\\d+)?\\s*nguoi(?:\\s+an)?\\s*[.)]?$");

    // ML Kit hay đọc "l" thành "I" hoa giữa câu: "cá Ióc"
    private static final Pattern OCR_CAPITAL_I = Pattern.compile("(?<=[\\p{L}\\d,] )I(?=\\p{Ll})");

    private static final Locale VIETNAMESE = Locale.forLanguageTag("vi");

    private RecipeTextParser() {
    }

    public static Result parse(@Nullable String text) {
        Result result = new Result();
        if (text == null) {
            return result;
        }

        Section section = Section.NONE;
        boolean guessedSection = false;

        for (String rawLine : text.split("\\r?\\n")) {
            String line = fixOcrErrors(VietnameseText.toNfc(rawLine).trim());
            if (!containsLetterOrDigit(line)) {
                continue;
            }
            String folded = VietnameseText.fold(line);

            // 1. Dòng tiêu đề → đổi phần
            Section header = detectHeader(line, folded);
            if (header != null) {
                section = header;
                guessedSection = false;
                handleHeaderLine(result, header, line, folded);
                continue;
            }

            // 2. Dòng thông tin thời gian / khẩu phần
            if (isInfoLine(folded)) {
                readInfo(result, folded);
                continue;
            }

            // 3. Bỏ ký hiệu đầu dòng ("- ", "1. ", "Bước 2:")
            Marker marker = Marker.NONE;
            int contentStart = 0;
            Matcher m;
            if ((m = STEP_WORD.matcher(folded)).find() || (m = NUMBERED.matcher(folded)).find()) {
                marker = Marker.NUMBERED;
                contentStart = m.end();
            } else if ((m = BULLET.matcher(folded)).find()) {
                marker = Marker.BULLET;
                contentStart = m.end();
            }
            String content = line.substring(contentStart).trim();

            // 4. Chưa vào phần nào: tên món, hoặc đoán phần theo ký hiệu đầu dòng
            if (section == Section.NONE) {
                boolean startsWithQuantity = LEADING_QTY.matcher(folded).find();
                if (result.name.isEmpty() && marker == Marker.NONE && !startsWithQuantity) {
                    result.name = cleanName(line, folded);
                    continue;
                }
                if (marker == Marker.NUMBERED) {
                    section = Section.STEPS;
                    guessedSection = true;
                } else if (marker == Marker.BULLET || startsWithQuantity) {
                    section = Section.INGREDIENTS;
                    guessedSection = true;
                } else {
                    result.otherLines.add(line);
                    continue;
                }
            } else if (section == Section.INGREDIENTS && guessedSection && marker == Marker.NUMBERED) {
                section = Section.STEPS;
            }

            // 5. Thêm vào phần đang đọc
            if (section == Section.INGREDIENTS) {
                // Tiêu đề nhỏ trong phần nguyên liệu, vd "Nước dùng:" → bỏ qua
                if (content.endsWith(":") && !containsDigit(content)) {
                    continue;
                }
                addIngredient(result, content);
            } else {
                addStepLine(result, content, marker != Marker.NONE);
            }
        }

        for (Step step : result.steps) {
            step.content = step.content.trim();
            step.timerMinutes = parseMinutes(VietnameseText.fold(step.content));
        }
        result.steps.removeIf(step -> step.content.isEmpty());
        return result;
    }

    @Nullable
    private static Section detectHeader(String line, String folded) {
        Matcher prefix = HEADER_PREFIX.matcher(folded);
        String rest = prefix.find() ? folded.substring(prefix.end()) : folded;
        if (matchesHeader(rest, INGREDIENT_HEADERS, line)) {
            return Section.INGREDIENTS;
        }
        if (matchesHeader(rest, STEP_HEADERS, line)) {
            return Section.STEPS;
        }
        return null;
    }

    /** Từ khoá + trông giống tiêu đề (chỉ có từ khoá, có ":", hoặc viết HOA), để câu thường không bị coi là tiêu đề. */
    private static boolean matchesHeader(String folded, String[] keywords, String line) {
        for (String keyword : keywords) {
            if (!folded.startsWith(keyword)) {
                continue;
            }
            String after = folded.substring(keyword.length()).trim();
            if (after.isEmpty() || after.startsWith(":") || after.startsWith("(")
                    || after.startsWith("-") || after.startsWith("–")
                    || line.endsWith(":") || isAllUpperCase(line)) {
                return true;
            }
        }
        return false;
    }

    private static void handleHeaderLine(Result result, Section header, String line, String folded) {
        if (result.servings == 0) {
            result.servings = parseServings(folded);
        }
        int colon = line.indexOf(':');
        if (colon < 0) {
            return;
        }
        String inline = line.substring(colon + 1).trim();
        if (inline.isEmpty()) {
            return;
        }
        if (header == Section.INGREDIENTS) {
            for (String part : inline.split("[,;]")) {
                addIngredient(result, part.trim());
            }
        } else {
            addStepLine(result, inline, true);
        }
    }

    private static boolean isInfoLine(String folded) {
        for (String prefix : INFO_PREFIXES) {
            if (folded.startsWith(prefix)) {
                return true;
            }
        }
        return SERVINGS_LINE.matcher(folded).matches();
    }

    private static void readInfo(Result result, String folded) {
        if (result.cookTimeMinutes == 0) {
            result.cookTimeMinutes = parseMinutes(folded);
        }
        if (result.servings == 0) {
            result.servings = parseServings(folded);
        }
    }

    /** "1 giờ 30 phút" → 90, "1h30" → 90, "35p" → 35. */
    static int parseMinutes(String folded) {
        double total = 0;
        Matcher hours = HOURS.matcher(folded);
        while (hours.find()) {
            total += parseNumber(hours.group(1)) * 60;
            if (hours.group(2) != null) {
                total += Integer.parseInt(hours.group(2));
            }
        }
        Matcher minutes = MINUTES.matcher(folded);
        while (minutes.find()) {
            total += Integer.parseInt(minutes.group(1));
        }
        return (int) Math.round(total);
    }

    /** "4 người", "4-6 người", "Khẩu phần: 4" → 4. */
    static int parseServings(String folded) {
        Matcher m = SERVINGS.matcher(folded);
        if (m.find()) {
            return Integer.parseInt(m.group(1));
        }
        m = SERVINGS_AFTER_LABEL.matcher(folded);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    private static String cleanName(String line, String folded) {
        Matcher prefix = NAME_PREFIX.matcher(folded);
        String name = prefix.find() ? line.substring(prefix.end()).trim() : line;
        if (isAllUpperCase(name)) {
            name = name.toLowerCase(VIETNAMESE);
        }
        return capitalize(trimPunctuation(name));
    }

    private static void addIngredient(Result result, String text) {
        Ingredient ingredient = parseIngredient(text);
        if (ingredient != null) {
            result.ingredients.add(ingredient);
        }
    }

    /** Một dòng nguyên liệu → Ingredient; thử lần lượt 5 mẫu bên dưới. Không có tên → null. */
    @Nullable
    static Ingredient parseIngredient(String text) {
        text = VietnameseText.toNfc(text).trim();
        String folded = VietnameseText.fold(text);
        Ingredient ingredient = new Ingredient();

        // 1. "vừa ăn", "tùy thích" ở cuối
        Matcher toTaste = TO_TASTE.matcher(folded);
        if (toTaste.find()) {
            ingredient.name = text.substring(0, toTaste.start());
            return finishIngredient(ingredient);
        }

        // 2. "Tên: số lượng đơn vị"
        int colon = text.indexOf(':');
        if (colon > 0 && readLeadingQuantity(ingredient, text.substring(colon + 1).trim())) {
            String extra = ingredient.name;
            ingredient.name = text.substring(0, colon) + (extra.isEmpty() ? "" : " " + extra);
            return finishIngredient(ingredient);
        }

        // 3. "số lượng đơn vị tên"
        if (readLeadingQuantity(ingredient, text)) {
            return finishIngredient(ingredient);
        }

        // 4. "tên số lượng đơn vị"
        Matcher trailing = TRAILING_QTY.matcher(folded);
        if (trailing.find()) {
            String unitFolded = trailing.group(3).trim();
            if (unitFolded.isEmpty() || isUnit(unitFolded)) {
                ingredient.name = text.substring(0, trailing.end(1));
                ingredient.quantity = parseNumber(trailing.group(2));
                ingredient.unit = text.substring(trailing.start(3), trailing.end(3)).trim().toLowerCase(VIETNAMESE);
                return finishIngredient(ingredient);
            }
        }

        // 5. Chỉ có tên
        ingredient.name = text;
        return finishIngredient(ingredient);
    }

    /** Đọc "số lượng [đơn vị] [phần còn lại]" ở đầu chuỗi. */
    private static boolean readLeadingQuantity(Ingredient ingredient, String text) {
        String folded = VietnameseText.fold(text);
        Matcher m = LEADING_QTY.matcher(folded);
        if (!m.find()) {
            return false;
        }
        int unitStart = m.end();
        int unitLength = matchUnit(folded, unitStart);
        ingredient.quantity = parseNumber(m.group(1));
        ingredient.unit = text.substring(unitStart, unitStart + unitLength).toLowerCase(VIETNAMESE);
        ingredient.name = text.substring(unitStart + unitLength).trim();
        return true;
    }

    /** Đơn vị phải là nguyên từ: "g" khớp "500 g cá" nhưng không khớp "500 gà". */
    private static int matchUnit(String folded, int start) {
        for (String unit : UNITS) {
            int end = start + unit.length();
            if (folded.startsWith(unit, start)
                    && (end == folded.length() || !Character.isLetter(folded.charAt(end)))) {
                return unit.length();
            }
        }
        return 0;
    }

    private static boolean isUnit(String folded) {
        for (String unit : UNITS) {
            if (unit.equals(folded)) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static Ingredient finishIngredient(Ingredient ingredient) {
        ingredient.name = capitalize(trimPunctuation(ingredient.name));
        return ingredient.name.isEmpty() ? null : ingredient;
    }

    /** Có ký hiệu đầu dòng → bước mới; không có mà bước trước chưa hết câu → nối vào bước trước. */
    private static void addStepLine(Result result, String content, boolean hasMarker) {
        List<Step> steps = result.steps;
        if (!hasMarker && !steps.isEmpty()) {
            Step last = steps.get(steps.size() - 1);
            if (!endsSentence(last.content) || startsWithLowerCase(content)) {
                last.content = (last.content + " " + content).trim();
                return;
            }
        }
        Step step = new Step();
        step.content = content;
        steps.add(step);
    }

    private static boolean endsSentence(String text) {
        String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            return false;
        }
        char last = trimmed.charAt(trimmed.length() - 1);
        return last == '.' || last == '!' || last == '?' || last == ':';
    }

    static double parseNumber(String text) {
        try {
            String value = text.trim();
            if (value.contains("/")) {
                double whole = 0;
                String[] parts = value.split("\\s+");
                if (parts.length == 2) {
                    whole = Double.parseDouble(parts[0]);
                    value = parts[1];
                }
                String[] fraction = value.split("/");
                double denominator = Double.parseDouble(fraction[1]);
                return denominator == 0 ? whole : whole + Double.parseDouble(fraction[0]) / denominator;
            }
            return Double.parseDouble(value.replace(',', '.'));
        } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
            return 0;
        }
    }

    static String fixOcrErrors(String line) {
        return OCR_CAPITAL_I.matcher(line).replaceAll("l");
    }

    private static boolean isAllUpperCase(String text) {
        boolean hasLetter = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isLowerCase(c)) {
                return false;
            }
            if (Character.isLetter(c)) {
                hasLetter = true;
            }
        }
        return hasLetter;
    }

    private static boolean startsWithLowerCase(String text) {
        return !text.isEmpty() && Character.isLowerCase(text.charAt(0));
    }

    private static boolean containsLetterOrDigit(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (Character.isLetterOrDigit(text.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsDigit(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (Character.isDigit(text.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private static String trimPunctuation(String text) {
        return text.replaceAll("^[\\s\\-–—•*+:,;.]+|[\\s\\-–—:,;.]+$", "");
    }

    private static String capitalize(String text) {
        if (text.isEmpty()) {
            return text;
        }
        return text.substring(0, 1).toUpperCase(VIETNAMESE) + text.substring(1);
    }
}

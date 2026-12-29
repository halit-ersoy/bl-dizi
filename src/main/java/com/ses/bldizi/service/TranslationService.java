package com.ses.bldizi.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.HtmlUtils;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class TranslationService {

    private static final Logger logger = LoggerFactory.getLogger(TranslationService.class);
    private final String API_URL = "https://api.mymemory.translated.net/get";
    private final RestTemplate restTemplate = new RestTemplate();

    @Cacheable(value = "translatedTexts", key = "#text", unless = "#result == null || #result.isEmpty()")
    public String translateToTurkish(String text) {
        if (text == null || text.trim().isEmpty()) {
            return "";
        }

        if (isAlreadyTurkish(text)) {
            return text.trim();
        }

        if (text.length() <= 400) {
            String translated = performSingleTranslation(text);
            return (translated != null && !translated.trim().isEmpty()) ? translated.trim() : text.trim();
        }

        StringBuilder translatedFull = new StringBuilder();
        String[] chunks = splitIntoChunks(text, 400);

        for (String chunk : chunks) {
            if (chunk.trim().isEmpty()) continue;
            String translatedChunk = performSingleTranslation(chunk);
            if (translatedChunk != null && !translatedChunk.trim().isEmpty()) {
                translatedFull.append(translatedChunk.trim()).append(" ");
            } else {
                translatedFull.append(chunk.trim()).append(" ");
            }
        }

        String result = translatedFull.toString().trim();
        return !result.isEmpty() ? result : text.trim();
    }

    private String performSingleTranslation(String text) {
        if (text == null || text.trim().isEmpty()) return "";
        try {
            URI uri = UriComponentsBuilder.fromUriString(API_URL)
                    .queryParam("q", text.trim())
                    .queryParam("langpair", "autodetect|tr")
                    .build()
                    .encode()
                    .toUri();

            @SuppressWarnings("unchecked")
            Map<String, Object> response = restTemplate.getForObject(uri, Map.class);

            if (response != null && response.containsKey("responseData")) {
                @SuppressWarnings("unchecked")
                Map<String, Object> responseData = (Map<String, Object>) response.get("responseData");
                if (responseData != null && responseData.containsKey("translatedText")) {
                    String translated = (String) responseData.get("translatedText");
                    if (translated != null && !translated.trim().isEmpty()) {
                        if (translated.toUpperCase().contains("MYMEMORY WARNING:") ||
                            translated.toUpperCase().contains("QUERY LENGTH LIMIT EXCEEDED")) {
                            logger.warn("MyMemory quota or length warning: {}", translated);
                            return text;
                        }
                        return HtmlUtils.htmlUnescape(translated.trim());
                    }
                }
            }
        } catch (Exception e) {
            logger.warn("MyMemory Translation error: {}", e.getMessage());
        }
        return text;
    }

    private String[] splitIntoChunks(String text, int limit) {
        List<String> chunks = new ArrayList<>();
        int length = text.length();
        int start = 0;

        while (start < length) {
            int end = Math.min(start + limit, length);

            if (end < length) {
                int sentenceBreak = -1;
                for (int i = end; i > start + (limit / 2); i--) {
                    char c = text.charAt(i);
                    if (c == '\n' || ((c == '.' || c == '!' || c == '?') && (i + 1 == length || Character.isWhitespace(text.charAt(i + 1))))) {
                        sentenceBreak = i + 1;
                        break;
                    }
                }

                if (sentenceBreak != -1) {
                    end = sentenceBreak;
                } else {
                    int lastSpace = text.lastIndexOf(' ', end);
                    if (lastSpace > start + 50) {
                        end = lastSpace;
                    }
                }
            }

            chunks.add(text.substring(start, end).trim());
            start = end;
            while (start < length && (text.charAt(start) == ' ' || text.charAt(start) == '\n')) {
                start++;
            }
        }
        return chunks.toArray(new String[0]);
    }

    public boolean isAlreadyTurkish(String text) {
        if (text == null || text.trim().isEmpty()) return true;

        if (text.matches(".*[\\p{IsHangul}\\p{IsHiragana}\\p{IsKatakana}\\p{IsHan}\\p{IsCyrillic}].*")) {
            return false;
        }

        String lower = " " + text.toLowerCase().replaceAll("[.,!?;:()\\[\\]\"']", " ") + " ";
        String[] englishMarkers = {
            " was born", " is an actor", " is a south korean", " is a japanese",
            " is a chinese", " known for", " best known for", " graduated from",
            " her career", " his career", " film debut", " appeared in",
            " began his", " began her", " she has", " he has", " starred in",
            " falls in love", " discovers that", " story of ", " follows the "
        };

        int englishScore = 0;
        for (String marker : englishMarkers) {
            if (lower.contains(marker)) {
                englishScore++;
            }
        }

        String[] englishWords = {
            " the ", " and ", " with ", " from ", " that ", " this ", " his ", " her ",
            " their ", " who ", " when ", " after ", " before ", " into ", " about ",
            " while ", " between ", " becomes ", " lives ", " meets ", " love ", " story "
        };
        int englishWordScore = 0;
        for (String w : englishWords) {
            if (lower.contains(w)) {
                englishWordScore++;
            }
        }

        String[] turkishWords = {
            " ve ", " bir ", " için ", " ile ", " bu ", " olan ", " olarak ", " ama ",
            " gibi ", " kendi ", " kadar ", " sonra ", " önce ", " ancak ", " arasında ",
            " karşı ", " olur ", " eder ", " başlar ", " anlatılır ", " konu ", " genç "
        };
        int turkishWordScore = 0;
        for (String w : turkishWords) {
            if (lower.contains(w)) {
                turkishWordScore++;
            }
        }

        long turkishCharCount = text.chars()
                .filter(ch -> ch == 'ç' || ch == 'ğ' || ch == 'ı' || ch == 'ö' || ch == 'ş' || ch == 'ü' ||
                              ch == 'Ç' || ch == 'Ğ' || ch == 'İ' || ch == 'Ö' || ch == 'Ş' || ch == 'Ü')
                .count();

        if (englishScore >= 2 && turkishCharCount < 3) {
            return false;
        }
        if (englishScore >= 1 && turkishCharCount == 0) {
            return false;
        }
        if (englishWordScore >= 3 && turkishWordScore == 0) {
            return false;
        }
        if (englishWordScore >= 2 && turkishWordScore == 0 && turkishCharCount < 3) {
            return false;
        }

        return turkishCharCount >= 3 || (turkishWordScore >= 2 && englishWordScore <= 1);
    }
}

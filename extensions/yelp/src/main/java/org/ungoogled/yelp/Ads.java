package org.ungoogled.yelp;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;

/**
 * Hide ads: Yelp's sponsored results never reach the screen.
 *
 * Search: the search answer is JSON. Before Yelp reads it, the ad lists (sponsored results, local ads, brand
 * ads), their id maps, any result marked as an ad, sponsored carousels and the ad slots in the page layout are
 * taken out, so the list and the map only show organic results.
 *
 * Business page: Yelp builds the page from a list of components; its ad components (sponsored businesses
 * above and below the reviews, "sponsored gems", offer ads) are replaced by Yelp's own empty component.
 *
 * Home: the home answer is a list of components; ad components (sponsored posts and video ads in the feed) are
 * not mapped, so they never reach the screen.
 */
public final class Ads {
    private static final String TAG = "UY";

    /** Top-level lists of ads in the search answer. */
    private static final String[] AD_LISTS = {"ad_business_search_results", "local_ads", "brand_search_results"};
    /** The id maps the page layout reads those ads from. */
    private static final String[] AD_MAPS = {
        "ad_business_search_result_id_map", "local_ad_id_map", "brand_search_result_id_map",
    };
    /** Layout components that show an ad. */
    private static final Set<String> AD_COMPONENTS = new HashSet<>(Arrays.asList(
        "ad_business_search_result", "brand_search_result"));
    /** Layout sections that hold only ads (and the separators between them). */
    private static final Set<String> AD_SECTIONS = new HashSet<>(Arrays.asList(
        "top_ads", "bottom_ads", "separators_in_bottom_ads"));
    /** Business page components that show ads, by their enum constant names. */
    private static final Set<String> BIZ_AD_COMPONENTS = new HashSet<>(Arrays.asList(
        "LOCAL_ADS", "SPONSORED_GEMS", "OFFER_ADS"));

    private Ads() {
    }

    /** True for a business page component that shows ads. */
    public static boolean isBizAd(Object component) {
        boolean ad = component instanceof Enum && BIZ_AD_COMPONENTS.contains(((Enum<?>) component).name());
        if (ad && Log.isLoggable(TAG, Log.DEBUG)) Log.d(TAG, "business page ad hidden: " + component);
        return ad;
    }

    /**
     * True for a home component that is an ad: one whose type or identifier has an "ad"/"ads"/"sponsored" word,
     * like "native_video_ad_component" or "business_spotlight_ads_post_feed_item_component.0".
     */
    public static boolean isHomeAd(String identifier, String type) {
        boolean ad = hasAdWord(type) || hasAdWord(identifier);
        if (Log.isLoggable(TAG, Log.DEBUG)) Log.d(TAG, "home component " + type + " / " + identifier + (ad ? ": hidden" : ""));
        return ad;
    }

    private static boolean hasAdWord(String s) {
        if (s == null) return false;
        // Whole words between separators only: identifiers end in hex hashes, which can contain "ad".
        for (String word : s.toLowerCase(java.util.Locale.ROOT).split("[^a-z0-9]+")) {
            if (word.equals("ad") || word.equals("ads") || word.equals("sponsored")) return true;
        }
        return false;
    }

    /** Takes the ads out of a search answer, in place. Never throws. */
    public static void cleanSearch(JSONObject response) {
        if (response == null) return;
        int removed = 0;
        try {
            for (String key : AD_LISTS) {
                JSONArray list = response.optJSONArray(key);
                if (list != null) removed += list.length();
                response.remove(key);
            }
            JSONObject maps = response.optJSONObject("data_map");
            if (maps != null) {
                for (String key : AD_MAPS) maps.remove(key);
            }
            JSONArray results = response.optJSONArray("business_search_results");
            if (results != null) {
                JSONArray kept = new JSONArray();
                for (int i = 0; i < results.length(); i++) {
                    JSONObject result = results.optJSONObject(i);
                    if (result != null && result.optBoolean("is_ad")) {
                        removed++;
                    } else {
                        kept.put(results.opt(i));
                    }
                }
                response.put("business_search_results", kept);
            }
            Set<String> adSeparators = adSeparators(maps);
            JSONObject screens = response.optJSONObject("screen_configurations");
            if (screens != null) {
                for (Iterator<String> it = screens.keys(); it.hasNext(); ) {
                    JSONObject screen = screens.optJSONObject(it.next());
                    if (screen != null) removed += cleanSections(screen.optJSONArray("sections"), adSeparators);
                }
            }
            JSONArray mapping = response.optJSONArray("search_section_mapping");
            if (mapping != null) {
                JSONArray kept = new JSONArray();
                for (int i = 0; i < mapping.length(); i++) {
                    JSONArray group = mapping.optJSONArray(i);
                    if (group == null) {
                        kept.put(mapping.opt(i));
                        continue;
                    }
                    JSONArray keptGroup = new JSONArray();
                    for (int j = 0; j < group.length(); j++) {
                        JSONObject section = group.optJSONObject(j);
                        if (section != null && AD_SECTIONS.contains(section.optString("section_id"))) continue;
                        keptGroup.put(group.opt(j));
                    }
                    kept.put(keptGroup);
                }
                response.put("search_section_mapping", kept);
            }
        } catch (Throwable t) {
            Log.w(TAG, "search ads: " + t);
        }
        if (Log.isLoggable(TAG, Log.DEBUG)) Log.d(TAG, "search ads removed: " + removed);
    }

    /**
     * The separators that are ads themselves: sponsored carousels ("Featured Takeout Options") carry the ad
     * context of each business they show. They are dropped from the id map too.
     */
    private static Set<String> adSeparators(JSONObject maps) {
        Set<String> ids = new HashSet<>();
        JSONObject separators = maps != null ? maps.optJSONObject("search_separator_id_map") : null;
        if (separators == null) return ids;
        for (Iterator<String> it = separators.keys(); it.hasNext(); ) {
            String id = it.next();
            JSONObject separator = separators.optJSONObject(id);
            if (separator == null) continue;
            JSONObject carousel = separator.optJSONObject("generic_carousel");
            JSONObject context = carousel != null ? carousel.optJSONObject("ad_context_map") : separator.optJSONObject("ad_context_map");
            if (context != null && context.length() > 0) ids.add(id);
        }
        for (String id : ids) separators.remove(id);
        return ids;
    }

    private static boolean isAdSeparator(JSONObject component, Set<String> adSeparators) {
        if (adSeparators.isEmpty() || !"search_separator".equals(component.optString("component_type"))) return false;
        JSONObject seed = component.optJSONObject("seed_data");
        return adSeparators.contains(component.optString("identifier")) ||
            (seed != null && adSeparators.contains(seed.optString("search_separator_id")));
    }

    /** Drops ad sections and ad components from a layout's sections; returns how many components went. */
    private static int cleanSections(JSONArray sections, Set<String> adSeparators) throws Exception {
        if (sections == null) return 0;
        int removed = 0;
        for (int i = sections.length() - 1; i >= 0; i--) {
            JSONObject section = sections.optJSONObject(i);
            if (section == null) continue;
            JSONArray components = section.optJSONArray("components");
            if (AD_SECTIONS.contains(section.optString("id"))) {
                removed += components != null ? components.length() : 0;
                sections.remove(i);
                continue;
            }
            if (components == null) continue;
            JSONArray kept = new JSONArray();
            for (int j = 0; j < components.length(); j++) {
                JSONObject component = components.optJSONObject(j);
                if (component != null && (AD_COMPONENTS.contains(component.optString("component_type")) ||
                    isAdSeparator(component, adSeparators))) {
                    removed++;
                } else {
                    kept.put(components.opt(j));
                }
            }
            section.put("components", kept);
        }
        return removed;
    }
}

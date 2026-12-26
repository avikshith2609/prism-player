package com.brouken.player;

import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.SwitchPreferenceCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.brouken.player.dovi.DoviDeviceSupport;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.MissingResourceException;

public class SettingsActivity extends AppCompatActivity {

    @Override
    protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(AppLanguage.wrap(base));
    }

    static RecyclerView recyclerView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // (before anything touches the window, which takes its background from the theme)
        if (com.brouken.player.tracker.Look.isSand(this)) {
            setTheme(R.style.Theme_Prism_Settings_Sand);
        }

        if (Build.VERSION.SDK_INT >= 29) {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            );
            getWindow().setNavigationBarColor(Color.TRANSPARENT);

            if (Build.VERSION.SDK_INT >= 35) {
                int nightModeFlags = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;

                if (nightModeFlags == Configuration.UI_MODE_NIGHT_YES) {
                    getWindow().getDecorView().setSystemUiVisibility(0);
                } else if (nightModeFlags == Configuration.UI_MODE_NIGHT_NO) {
                    getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
                }
            }
        }

        super.onCreate(savedInstanceState);

        setContentView(R.layout.settings_activity);
        if (savedInstanceState == null) {
            getSupportFragmentManager()
                    .beginTransaction()
                    .replace(R.id.settings, new SettingsFragment())
                    .commit();
        }
        ActionBar actionBar = getSupportActionBar();
        if (actionBar != null) {
            actionBar.setDisplayHomeAsUpEnabled(true);
        }

        if (Build.VERSION.SDK_INT >= 29) {
            LinearLayout layout = findViewById(R.id.settings_layout);
            layout.setOnApplyWindowInsetsListener((view, windowInsets) -> {
                view.setPadding(windowInsets.getSystemWindowInsetLeft(),
                        windowInsets.getSystemWindowInsetTop(),
                        windowInsets.getSystemWindowInsetRight(),
                        0);
                if (recyclerView != null) {
                    recyclerView.setPadding(0,0,0, windowInsets.getSystemWindowInsetBottom());
                }
                windowInsets.consumeSystemWindowInsets();
                return windowInsets;
            });
        }
    }

    public static class SettingsFragment extends PreferenceFragmentCompat {
        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            Prefs.initDefaults(getPreferenceManager().getSharedPreferences(), requireContext());
            setPreferencesFromResource(R.xml.root_preferences, rootKey);

            // The app's language: the device's, or one of its translations, each in its own name
            final ListPreference language = findPreference(AppLanguage.KEY);
            if (language != null) {
                final CharSequence[] entries = new CharSequence[AppLanguage.TAGS.length + 1];
                final CharSequence[] values = new CharSequence[AppLanguage.TAGS.length + 1];
                entries[0] = getString(R.string.pref_app_language_device);
                values[0] = "";
                for (int i = 0; i < AppLanguage.TAGS.length; i++) {
                    entries[i + 1] = AppLanguage.name(AppLanguage.TAGS[i]);
                    values[i + 1] = AppLanguage.TAGS[i];
                }
                language.setEntries(entries);
                language.setEntryValues(values);
                language.setOnPreferenceChangeListener((preference, value) -> {
                    AppLanguage.set(requireContext(), String.valueOf(value));
                    requireActivity().recreate();
                    return true;
                });
            }
            // Updates from GitHub (the release this was built from, and newer ones)
            final Preference update = findPreference("checkUpdate");
            if (update != null) {
                update.setSummary(getString(R.string.pref_check_update_summary, BuildConfig.VERSION_NAME));
                update.setOnPreferenceClickListener(preference -> {
                    Updater.check(requireActivity(), true);
                    return true;
                });
            }

            Preference preferenceConvertDV7 = findPreference(Prefs.PREF_KEY_CONVERT_DV7);
            if (preferenceConvertDV7 != null) {
                final DoviDeviceSupport doviSupport = DoviDeviceSupport.get();
                preferenceConvertDV7.setSummary(getString(R.string.pref_convert_dv7_summary) + "\n"
                        + getString(R.string.pref_convert_dv7_device,
                        getString(doviSupport.profile8 ? R.string.dv_supported : R.string.dv_not_supported),
                        getString(doviSupport.profile7 ? R.string.dv_supported : R.string.dv_not_supported)));
            }

            Preference preferenceHdr10Plus = findPreference(Prefs.PREF_KEY_CONVERT_DV_HDR10PLUS);
            if (preferenceHdr10Plus != null) {
                final DoviDeviceSupport doviSupport = DoviDeviceSupport.get();
                preferenceHdr10Plus.setSummary(getString(R.string.pref_convert_dv_hdr10plus_summary) + "\n"
                        + getString(R.string.pref_hdr10plus_device,
                        getString(DoviDeviceSupport.isDisplayHdr10Plus(requireContext()) ? R.string.dv_supported : R.string.dv_not_supported),
                        getString(!doviSupport.hdr10PlusDecoders.isEmpty() ? R.string.dv_supported : R.string.dv_not_supported)));
            }

            // Just Player's profile 7 fallback (profile 7 as plain HEVC) only acts on profile 7 video,
            // which never reaches the decoder while a conversion is on: greyed out with a note then.
            updateDolbyVisionFallback(null, false);
            final Preference.OnPreferenceChangeListener conversionChanged = (preference, newValue) -> {
                // Called before the new value is saved
                updateDolbyVisionFallback(preference.getKey(), Boolean.TRUE.equals(newValue));
                return true;
            };
            if (preferenceConvertDV7 != null) {
                preferenceConvertDV7.setOnPreferenceChangeListener(conversionChanged);
            }
            if (preferenceHdr10Plus != null) {
                preferenceHdr10Plus.setOnPreferenceChangeListener(conversionChanged);
            }

            // Profile built into the app: played as measured, no dialogue boost
            if (Prefs.getBundledProfile(requireContext()) != null) {
                Preference preferenceVirtualSurround = findPreference("virtualSurround");
                if (preferenceVirtualSurround != null) {
                    preferenceVirtualSurround.setSummary(R.string.pref_virtual_surround_summary_profile);
                }
                Preference preferenceDialogue = findPreference("virtualSurroundDialogue");
                if (preferenceDialogue != null) {
                    preferenceDialogue.setVisible(false);
                }
            }

            // MDBList key: never shown in the summary, only whether it's set
            androidx.preference.EditTextPreference preferenceMdbList = findPreference(Prefs.PREF_KEY_MDBLIST_KEY);
            if (preferenceMdbList != null) {
                preferenceMdbList.setSummaryProvider(preference -> {
                    final String key = ((androidx.preference.EditTextPreference) preference).getText();
                    return getString(key == null || key.trim().isEmpty()
                            ? R.string.pref_mdblist_key_summary_empty : R.string.pref_mdblist_key_summary_set);
                });
                preferenceMdbList.setOnBindEditTextListener(editText -> {
                    editText.setSingleLine(true);
                    editText.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                            | android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
                });
            }

            // (the tracker's "Add keys" comes straight to them)
            final String scrollTo = requireActivity().getIntent().getStringExtra("scrollTo");
            if (scrollTo != null && savedInstanceState == null && findPreference(scrollTo) != null) {
                scrollToPreference(scrollTo);
            }

            // TMDB key: likewise
            androidx.preference.EditTextPreference preferenceTmdb = findPreference(Prefs.PREF_KEY_TMDB_KEY);
            if (preferenceTmdb != null) {
                preferenceTmdb.setSummaryProvider(preference -> {
                    final String key = ((androidx.preference.EditTextPreference) preference).getText();
                    return getString(key == null || key.trim().isEmpty()
                            ? R.string.pref_tmdb_key_summary_empty : R.string.pref_tmdb_key_summary_set);
                });
                preferenceTmdb.setOnBindEditTextListener(editText -> {
                    editText.setSingleLine(true);
                    editText.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                            | android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
                });
            }

            // Gemini key (the tracker's AI picks): likewise
            androidx.preference.EditTextPreference preferenceGemini = findPreference(com.brouken.player.tracker.AiPicks.KEY);
            if (preferenceGemini != null) {
                preferenceGemini.setSummaryProvider(preference -> {
                    final String key = ((androidx.preference.EditTextPreference) preference).getText();
                    return getString(key == null || key.trim().isEmpty()
                            ? R.string.pref_gemini_key_summary_empty : R.string.pref_gemini_key_summary_set);
                });
                preferenceGemini.setOnBindEditTextListener(editText -> {
                    editText.setSingleLine(true);
                    editText.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                            | android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
                });
            }

            // The app's colors: shown at once
            final ListPreference colors = findPreference(com.brouken.player.tracker.Look.KEY);
            if (colors != null) {
                colors.setOnPreferenceChangeListener((preference, value) -> {
                    requireView().post(() -> requireActivity().recreate());
                    return true;
                });
            }

            Preference preferenceAutoPiP = findPreference("autoPiP");
            if (preferenceAutoPiP != null) {
                preferenceAutoPiP.setEnabled(Utils.isPiPSupported(this.getContext()));
            }
            // A TV is always landscape: its portrait ambient lights would never be used
            if (Utils.isTvBox(this.getContext())) {
                final Preference portraitAll = findPreference(Prefs.ambientOrientationKey(true));
                if (portraitAll != null) {
                    portraitAll.setVisible(false);
                }
                for (String shape : Prefs.AMBIENT_SHAPES) {
                    final Preference portrait = findPreference(Prefs.ambientKey(true, shape));
                    if (portrait != null) {
                        portrait.setVisible(false);
                    }
                }
            }
            Preference preferenceFrameRateMatching = findPreference("frameRateMatching");
            if (preferenceFrameRateMatching != null) {
                preferenceFrameRateMatching.setEnabled(Build.VERSION.SDK_INT >= 23);
            }
            ListPreference listPreferenceFileAccess = findPreference("fileAccess");
            if (listPreferenceFileAccess != null) {
                List<String> entries = new ArrayList<>(Arrays.asList(getResources().getStringArray(R.array.file_access_entries)));
                List<String> values = new ArrayList<>(Arrays.asList(getResources().getStringArray(R.array.file_access_values)));
                if (Build.VERSION.SDK_INT < 30) {
                    int index = values.indexOf("mediastore");
                    entries.remove(index);
                    values.remove(index);
                }
                if (!Utils.hasSAFChooser(getContext().getPackageManager())) {
                    int index = values.indexOf("saf");
                    entries.remove(index);
                    values.remove(index);
                }
                listPreferenceFileAccess.setEntries(entries.toArray(new String[0]));
                listPreferenceFileAccess.setEntryValues(values.toArray(new String[0]));
            }

            ListPreference listPreferenceLanguageAudio = findPreference("languageAudio");
            if (listPreferenceLanguageAudio != null) {
                LinkedHashMap<String, String> entries = new LinkedHashMap<>();
                entries.put(Prefs.TRACK_DEFAULT, getString(R.string.pref_language_track_default));
                entries.put(Prefs.TRACK_DEVICE, getString(R.string.pref_language_track_device));
                entries.putAll(getLanguages());
                listPreferenceLanguageAudio.setEntries(entries.values().toArray(new String[0]));
                listPreferenceLanguageAudio.setEntryValues(entries.keySet().toArray(new String[0]));
            }
            // The second choice: when the first language isn't in the video
            ListPreference listPreferenceLanguageAudio2 = findPreference("languageAudio2");
            if (listPreferenceLanguageAudio2 != null) {
                LinkedHashMap<String, String> entries = new LinkedHashMap<>();
                entries.put("", getString(R.string.pref_language_audio2_none));
                entries.putAll(getLanguages());
                listPreferenceLanguageAudio2.setEntries(entries.values().toArray(new String[0]));
                listPreferenceLanguageAudio2.setEntryValues(entries.keySet().toArray(new String[0]));
            }
        }

        private boolean isSwitchOn(String key) {
            final SwitchPreferenceCompat preference = findPreference(key);
            return preference != null && preference.isChecked();
        }

        /**
         * @param changedKey a conversion switch that is being changed (its new value is not saved yet), or null
         * @param newValue   its new value
         */
        private void updateDolbyVisionFallback(@Nullable String changedKey, boolean newValue) {
            final SwitchPreferenceCompat fallback = findPreference("mapDV7ToHevc");
            if (fallback == null) {
                return;
            }
            final boolean convertDV7 = Prefs.PREF_KEY_CONVERT_DV7.equals(changedKey)
                    ? newValue : isSwitchOn(Prefs.PREF_KEY_CONVERT_DV7);
            final boolean convertHdr10Plus = Prefs.PREF_KEY_CONVERT_DV_HDR10PLUS.equals(changedKey)
                    ? newValue : isSwitchOn(Prefs.PREF_KEY_CONVERT_DV_HDR10PLUS);
            if (convertDV7 || convertHdr10Plus) {
                // The Dolby Vision to HDR10+ conversion takes precedence over the profile 8.1 one
                final String note = getString(convertHdr10Plus
                        ? R.string.pref_map_dv7_not_needed_hdr10plus : R.string.pref_map_dv7_not_needed);
                fallback.setSummaryOn(note);
                fallback.setSummaryOff(note);
                fallback.setEnabled(false);
            } else {
                fallback.setSummaryOn(R.string.pref_map_dv7_on);
                fallback.setSummaryOff(R.string.pref_map_dv7_off);
                fallback.setEnabled(true);
            }
        }

        @Override
        public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
            super.onViewCreated(view, savedInstanceState);
            if (Build.VERSION.SDK_INT >= 29) {
                recyclerView = getListView();
            }
        }

        LinkedHashMap<String, String> getLanguages() {
            LinkedHashMap<String, String> languages = new LinkedHashMap<>();
            for (Locale locale : Locale.getAvailableLocales()) {
                try {
                    // MissingResourceException: Couldn't find 3-letter language code for zz
                    String key = locale.getISO3Language();
                    String language = locale.getDisplayLanguage();
                    int length = language.isEmpty() ? 0 : language.offsetByCodePoints(0, 1);
                    if (!language.isEmpty()) {
                        language = language.substring(0, length).toUpperCase(locale) + language.substring(length);
                    }
                    String value = language + " [" + key + "]";
                    languages.put(key, value);
                } catch (MissingResourceException e) {
                    e.printStackTrace();
                }
            }
            Collator collator = Collator.getInstance();
            collator.setStrength(Collator.PRIMARY);
            Utils.orderByValue(languages, collator::compare);
            return languages;
        }
    }
}
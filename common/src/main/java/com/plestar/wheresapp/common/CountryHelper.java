package com.plestar.wheresapp.common;

import android.content.Context;
import android.telephony.TelephonyManager;
import com.google.i18n.phonenumbers.PhoneNumberUtil;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class CountryHelper {

    public static class CountryItem {
        private final String name;
        private final String code;
        private final String iso;
        private final String flag;

        public CountryItem(String name, String code, String iso, String flag) {
            this.name = name;
            this.code = code;
            this.iso = iso;
            this.flag = flag;
        }

        public String getName() { return name; }
        public String getCode() { return code; }
        public String getIso() { return iso; }
        public String getFlag() { return flag; }
    }

    private static final Map<String, String> countryToCode = new HashMap<>();

    static {
        countryToCode.put("US", "+1");
        countryToCode.put("CA", "+1");
        countryToCode.put("IN", "+91");
        countryToCode.put("GB", "+44");
        countryToCode.put("AU", "+61");
        countryToCode.put("DE", "+49");
        countryToCode.put("FR", "+33");
        countryToCode.put("IT", "+39");
        countryToCode.put("ES", "+34");
        countryToCode.put("BR", "+55");
        countryToCode.put("RU", "+7");
        countryToCode.put("CN", "+86");
        countryToCode.put("JP", "+81");
        countryToCode.put("KR", "+82");
        countryToCode.put("PK", "+92");
        countryToCode.put("BD", "+880");
        countryToCode.put("AE", "+971");
        countryToCode.put("SA", "+966");
        countryToCode.put("SG", "+65");
        countryToCode.put("MY", "+60");
        countryToCode.put("ID", "+62");
        countryToCode.put("PH", "+63");
        countryToCode.put("VN", "+84");
        countryToCode.put("TH", "+66");
        countryToCode.put("ZA", "+27");
        countryToCode.put("MX", "+52");
        countryToCode.put("AR", "+54");
        countryToCode.put("CL", "+56");
        countryToCode.put("CO", "+57");
        countryToCode.put("PE", "+51");
        countryToCode.put("NZ", "+64");
        countryToCode.put("NL", "+31");
        countryToCode.put("BE", "+32");
        countryToCode.put("SE", "+46");
        countryToCode.put("NO", "+47");
        countryToCode.put("DK", "+45");
        countryToCode.put("FI", "+358");
        countryToCode.put("PL", "+48");
        countryToCode.put("PT", "+351");
        countryToCode.put("GR", "+30");
        countryToCode.put("TR", "+90");
        countryToCode.put("EG", "+20");
        countryToCode.put("NG", "+234");
        countryToCode.put("KE", "+254");
    }

    public static List<CountryItem> getAllCountries() {
        List<CountryItem> list = new ArrayList<>();
        try {
            PhoneNumberUtil phoneUtil = PhoneNumberUtil.getInstance();
            String[] isoCountries = Locale.getISOCountries();
            for (String iso : isoCountries) {
                int dialCode = phoneUtil.getCountryCodeForRegion(iso);
                if (dialCode > 0) {
                    String name = new Locale("", iso).getDisplayCountry(Locale.getDefault());
                    if (name != null && !name.trim().isEmpty()) {
                        String flag = getFlagEmoji(iso);
                        list.add(new CountryItem(name, "+" + dialCode, iso, flag));
                    }
                }
            }
            Collections.sort(list, (c1, c2) -> c1.getName().compareToIgnoreCase(c2.getName()));
        } catch (Exception e) {
            // Fallback to basic list if libphonenumber fails
            for (Map.Entry<String, String> entry : countryToCode.entrySet()) {
                String iso = entry.getKey();
                String code = entry.getValue();
                String name = new Locale("", iso).getDisplayCountry(Locale.getDefault());
                list.add(new CountryItem(name, code, iso, getFlagEmoji(iso)));
            }
        }
        return list;
    }

    public static String getFlagEmoji(String iso) {
        if (iso == null || iso.length() != 2) return "🌐";
        iso = iso.toUpperCase(Locale.US);
        try {
            int firstLetter = Character.codePointAt(iso, 0) - 0x41 + 0x1F1E6;
            int secondLetter = Character.codePointAt(iso, 1) - 0x41 + 0x1F1E6;
            return new String(Character.toChars(firstLetter)) + new String(Character.toChars(secondLetter));
        } catch (Exception e) {
            return "🌐";
        }
    }

    public static String detectCountryIso(Context context) {
        try {
            TelephonyManager tm = (TelephonyManager) context.getSystemService(Context.TELEPHONY_SERVICE);
            String countryIso = "";
            if (tm != null) {
                countryIso = tm.getNetworkCountryIso();
                if (countryIso == null || countryIso.isEmpty()) {
                    countryIso = tm.getSimCountryIso();
                }
            }
            if (countryIso == null || countryIso.isEmpty()) {
                countryIso = Locale.getDefault().getCountry();
            }
            if (countryIso != null && !countryIso.isEmpty()) {
                return countryIso.toUpperCase(Locale.US);
            }
        } catch (Exception e) {
            // fallback
        }
        return "IN";
    }

    public static String detectCountryCode(Context context) {
        String countryIso = detectCountryIso(context);
        try {
            int dialCode = PhoneNumberUtil.getInstance().getCountryCodeForRegion(countryIso);
            if (dialCode > 0) {
                return "+" + dialCode;
            }
        } catch (Exception e) {
            // fallback
        }
        String code = countryToCode.get(countryIso);
        return (code != null && !code.isEmpty()) ? code : "+91";
    }

    public static int getPhoneDigitLengthForCountry(String countryCodeOrIso) {
        if (countryCodeOrIso == null || countryCodeOrIso.trim().isEmpty()) return 10;
        try {
            PhoneNumberUtil phoneUtil = PhoneNumberUtil.getInstance();
            String regionCode = countryCodeOrIso.trim();
            if (regionCode.startsWith("+") || regionCode.matches("\\+?\\d+")) {
                int code = Integer.parseInt(regionCode.replace("+", ""));
                regionCode = phoneUtil.getRegionCodeForCountryCode(code);
            }
            if (regionCode != null && !regionCode.isEmpty() && !"ZZ".equals(regionCode)) {
                com.google.i18n.phonenumbers.Phonenumber.PhoneNumber example =
                        phoneUtil.getExampleNumberForType(regionCode.toUpperCase(Locale.US), PhoneNumberUtil.PhoneNumberType.MOBILE);
                if (example == null) {
                    example = phoneUtil.getExampleNumber(regionCode.toUpperCase(Locale.US));
                }
                if (example != null) {
                    int len = String.valueOf(example.getNationalNumber()).length();
                    if (len >= 5 && len <= 15) return len;
                }
            }
        } catch (Exception e) {
            // fallback
        }
        return 10;
    }

    public static String[] splitPhoneNumber(String fullPhone, Context context) {
        String defaultCode = detectCountryCode(context);
        if (fullPhone == null || fullPhone.isEmpty()) {
            return new String[]{defaultCode, ""};
        }
        String clean = fullPhone.replaceAll("[^0-9+]", "");
        if (!clean.startsWith("+")) {
            clean = "+" + clean;
        }

        if (!defaultCode.isEmpty() && clean.startsWith(defaultCode)) {
            return new String[]{defaultCode, clean.substring(defaultCode.length())};
        }

        for (String code : countryToCode.values()) {
            if (clean.startsWith(code)) {
                return new String[]{code, clean.substring(code.length())};
            }
        }

        return new String[]{defaultCode, clean.replace("+", "")};
    }

    public static String formatPhoneNumber(String phone, String detectedCode) {
        if (phone == null || phone.isEmpty()) return "";
        
        String cleanPhone = phone.replaceAll("[^0-9+]", "");
        
        if (cleanPhone.startsWith("+")) {
            return cleanPhone;
        }
        
        if (cleanPhone.startsWith("00")) {
            return "+" + cleanPhone.substring(2);
        }

        if (cleanPhone.length() >= 11) {
            return "+" + cleanPhone;
        }

        if (cleanPhone.length() == 10) {
            String code = (detectedCode == null || detectedCode.isEmpty()) ? "+91" : detectedCode;
            if (!code.startsWith("+")) code = "+" + code;
            return code + cleanPhone;
        }
        
        return cleanPhone;
    }
}



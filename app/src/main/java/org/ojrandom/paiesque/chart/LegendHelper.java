package org.ojrandom.paiesque.chart;

import android.content.Context;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;

import androidx.core.content.ContextCompat;

import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.managers.SettingsManager;
import org.ojrandom.paiesque.data.repositories.SettingsRepository;
import org.ojrandom.paiesque.logging.AppLogger;

import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.List;

/**
 * Generates educational legend content based on active layers and current settings
 * Each section corresponds to one active layer with DETAILS and EVIDENCE subsections
 */
public class LegendHelper {
    private static final String TAG = "LegendHelper";

    private final Context context;
    private final SettingsManager settingsManager;
    private final DecimalFormat df1 = new DecimalFormat("#0");
    private final DecimalFormat df2 = new DecimalFormat("#0.00");
    private final DecimalFormat df3 = new DecimalFormat("#0.000");

    // Color constants for zone indicators
    private final int colorGreen;
    private final int colorYellow;
    private final int colorRed;
    private final int colorBlue;
    private final int colorText;

    public LegendHelper(Context context, SettingsManager settingsManager) {
        this.context = context;
        this.settingsManager = settingsManager;

        // Get colors from theme
        this.colorGreen = ContextCompat.getColor(context, R.color.green);
        this.colorYellow = ContextCompat.getColor(context, R.color.average_yellow);
        this.colorRed = ContextCompat.getColor(context, R.color.high_red);
        this.colorBlue = ContextCompat.getColor(context, R.color.primaryColor);
        this.colorText = ContextCompat.getColor(context, R.color.text_primary);
    }

    /**
     * Generate legend sections for currently active layers
     * Always includes the active TRIMP method section at the top
     */
    public List<LegendSection> getSectionsForActiveLayers(SettingsRepository.ChartSettings settings) {
        List<LegendSection> sections = new ArrayList<>();

        // ALWAYS show active TRIMP method section at the top
        LegendSection activeMethodSection = createActiveTrimpMethodSection(settings.getTrimpMethod());
        if (activeMethodSection != null) {
            sections.add(activeMethodSection);
        }

        // Then add other active layers
        if (settings.isLayerTrimp()) {
            LegendSection trimpSection = createTrimpSection(settings.getTrimpMethod());
            if (trimpSection != null) {
                sections.add(trimpSection);
            }
        }

        if (settings.isLayer7day()) {
            LegendSection sevenDaySection = createSevenDaySection(settings.getTrimpMethod());
            if (sevenDaySection != null) {
                sections.add(sevenDaySection);
            }
        }

        if (settings.isLayerAcwrPol()) {
            List<LegendSection> acwrPolSections = createAcwrPolSections();
            sections.addAll(acwrPolSections);
        }

        if (settings.isLayerRhrDaily() || settings.isLayerRhrTrends()) {
            LegendSection rhrSection = createRhrSection();
            if (rhrSection != null) {
                sections.add(rhrSection);
            }
        }

        if (settings.isLayerHrvDaily() || settings.isLayerHrvTrends()) {
            LegendSection hrvSection = createHrvSection();
            if (hrvSection != null) {
                sections.add(hrvSection);
            }
        }

        AppLogger.d(TAG, "Generated " + sections.size() + " legend sections");
        return sections;
    }

    // ============= ACTIVE TRIMP METHOD SECTION (TOP) =============

    private LegendSection createActiveTrimpMethodSection(int methodId) {
        String methodName = getMethodName(methodId);
        String titleText = "■■ ACTIVE TRIMP METHOD: " + methodName;
        SpannableString title = new SpannableString(titleText);
        title.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, titleText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        List<LegendSection.SubSection> subSections = new ArrayList<>();

        // FORMULA & PARAMETERS subsection
        subSections.add(createMethodFormulaSubsection(methodId));

        // WHAT YOUR SCORES MEAN subsection
        subSections.add(createMethodInterpretationSubsection(methodId));

        // EVIDENCE & VALIDATION subsection
        subSections.add(createMethodEvidenceSubsection(methodId));

        // LIMITATIONS subsection
        subSections.add(createMethodLimitationsSubsection(methodId));

        // For PAI only, add special implementation explanation
        if (methodId == AppConstants.TrimpMethods.PAI) {
            subSections.add(createPaiImplementationSubsection());
        }

        // Add fitness usage explanation
        subSections.add(createFitnessUsageSubsection());

        return new LegendSection(title, subSections, null);
    }

    private LegendSection.SubSection createMethodFormulaSubsection(int methodId) {
        String headingText = "▼ FORMULA & PARAMETERS";
        SpannableString heading = new SpannableString(headingText);
        heading.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, headingText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        int hrRest = settingsManager.getManualRHR();
        int hrMax = settingsManager.getManualHrmax();
        boolean isFemale = "female".equals(settingsManager.getGender());
        String thresholdType = getThresholdTypeForMethod(methodId);
        int thresholdBpm = calculateThresholdBpm(thresholdType, hrRest, hrMax);

        // Calculate zone boundaries for display
        int hrLt = (int) Math.round(settingsManager.getHrLt());
        int lowBoundary = (int)(hrLt * 0.85);
        int highBoundary = (int)(hrLt * 1.05);
        String zoneBoundaries = "Low: <" + lowBoundary + " bpm, Moderate: " + lowBoundary + "-" + highBoundary + " bpm, High: >" + highBoundary + " bpm";

        String contentText;
        switch (methodId) {
            case AppConstants.TrimpMethods.BANISTER:
                double a = isFemale ? 0.86 : 0.64;
                double b = settingsManager.getBanisterB();
                contentText =
                        "TRIMP = duration × HRr × a × e^(b × HRr)\n" +
                                "where HRr = (HR - " + hrRest + ") / (" + hrMax + " - " + hrRest + ")\n\n" +
                                "Current values:\n" +
                                "• HRrest: " + hrRest + " bpm (" + settingsManager.getRhrMode() + ")\n" +
                                "• HRmax: " + hrMax + " bpm (" + settingsManager.getHrmaxMode() + ")\n" +
                                "• a coefficient: " + df2.format(a) + " (" + (isFemale ? "female" : "male") + ") [Morton et al., 1990]\n" +
                                "• b coefficient: " + df2.format(b) + " (current setting)\n\n" +
                                "Scoring threshold: " + thresholdBpm + " bpm (" + getThresholdDisplayName(thresholdType) + ")\n" +
                                "• " + getThresholdExplanation(thresholdType) + "\n\n" +
                                "Zone boundaries (based on lactate threshold):\n" +
                                "• " + zoneBoundaries + "\n\n" +
                                "Note: These zones are based on lactate threshold (LT), which is estimated from your fitness level. " +
                                "With training, LT shifts to a higher percentage of HRmax.\n\n" +
                                "Alternative thresholds you could choose:\n" +
                                "• 50% HRmax: Based on Edwards' five-zone model (1993)\n" +
                                "  - Provides moderate filtering, isolates training sessions\n" +
                                "• 50% HRR: Based on Karvonen's heart rate reserve method (1957)\n" +
                                "  - Personalizes threshold to your fitness level\n" +
                                "  - ACSM guidelines: 40-50% HRR for low-intensity training [Garber et al., 2011]";
                break;

            case AppConstants.TrimpMethods.ITRIMP:
                double itrimB = settingsManager.getItrimpB();
                contentText =
                        "iTRIMP = duration × HRr × e^(b × HRr)\n" +
                                "where HRr = (HR - " + hrRest + ") / (" + hrMax + " - " + hrRest + ")\n\n" +
                                "Current values:\n" +
                                "• HRrest: " + hrRest + " bpm (" + settingsManager.getRhrMode() + ")\n" +
                                "• HRmax: " + hrMax + " bpm (" + settingsManager.getHrmaxMode() + ")\n" +
                                "• b coefficient: " + df2.format(itrimB) + " (individualized)\n" +
                                "• Validated range: 1.5-4.0 [Stagno et al., 2007]\n\n" +
                                "Scoring threshold: " + thresholdBpm + " bpm (" + getThresholdDisplayName(thresholdType) + ")\n" +
                                "• " + getThresholdExplanation(thresholdType) + "\n\n" +
                                "Zone boundaries (based on lactate threshold):\n" +
                                "• " + zoneBoundaries + "\n\n" +
                                "Note: These zones are based on lactate threshold (LT), which is estimated from your fitness level. " +
                                "With training, LT shifts to a higher percentage of HRmax.\n\n" +
                                "Alternative thresholds you could choose:\n" +
                                "• 50% HRmax: Based on Edwards' five-zone model (1993)\n" +
                                "• 50% HRR: Based on Karvonen's heart rate reserve method (1957)";
                break;

            case AppConstants.TrimpMethods.CHENG:
                double chengBeta = settingsManager.getChengBeta();
                contentText =
                        "For HR ≤ LT (" + hrLt + " bpm):\n" +
                                "TRIMP = 0.5 × (HR - " + hrRest + ") / (" + hrLt + " - " + hrRest + ")\n\n" +
                                "For HR > LT:\n" +
                                "TRIMP = 0.5 + sexFactor × ((HR - " + hrLt + ")/(" + hrMax + " - " + hrLt + ")) × exp(β × ((HR - " + hrLt + ")/(" + hrMax + " - " + hrLt + ")))\n\n" +
                                "Current values:\n" +
                                "• HRrest: " + hrRest + " bpm\n" +
                                "• HRmax: " + hrMax + " bpm\n" +
                                "• LT: " + hrLt + " bpm (estimated from fitness level)\n" +
                                "• β coefficient: " + df3.format(chengBeta) + "\n" +
                                "• sexFactor: " + (isFemale ? "0.86" : "0.64") + "\n\n" +
                                "The 0.5 factor ensures continuity at LT — both formulas yield 0.5 at HR = LT.\n\n" +
                                "Scoring threshold: " + thresholdBpm + " bpm (" + getThresholdDisplayName(thresholdType) + ")\n" +
                                "• " + getThresholdExplanation(thresholdType) + "\n\n" +
                                "Zone boundaries (based on lactate threshold):\n" +
                                "• " + zoneBoundaries + "\n\n" +
                                "Note: The 85% and 105% boundaries are estimates based on Gaesser & Poole (1986). Individual thresholds may vary.";
                break;

            case AppConstants.TrimpMethods.PAI:
                String paiMethod = settingsManager.getPaiMethod();
                double calibration;
                String methodForDisplay;
                if ("banister".equals(paiMethod)) {
                    calibration = settingsManager.getPaiCalibrationBanister();
                    methodForDisplay = "Banister";
                } else if ("itrimp".equals(paiMethod)) {
                    calibration = settingsManager.getPaiCalibrationItrimp();
                    methodForDisplay = "iTRIMP";
                } else {
                    calibration = settingsManager.getPaiCalibrationLtTrimp();
                    methodForDisplay = "LT-TRIMP";
                }
                contentText =
                        "PAI = baseTRIMP × calibration × 100\n\n" +
                                "Current values:\n" +
                                "• Base method: " + methodForDisplay + "\n" +
                                "• Calibration factor: " + df2.format(calibration) + "\n" +
                                "• HRrest: " + hrRest + " bpm\n" +
                                "• HRmax: " + hrMax + " bpm\n\n" +
                                "Scoring threshold: " + thresholdBpm + " bpm (" + getThresholdDisplayName(thresholdType) + ")\n" +
                                "• Independent from base method threshold\n" +
                                "• " + getThresholdExplanation(thresholdType) + "\n\n" +
                                "Zone boundaries (based on lactate threshold):\n" +
                                "• " + zoneBoundaries + "\n\n" +
                                "Note: PAI uses the same zone definitions as the base method. The calibration factor scales the base TRIMP to a 0-100 scale.";
                break;

            default:
                return null;
        }

        SpannableString content = new SpannableString(contentText);
        applyBasicFormatting(content);

        return new LegendSection.SubSection(heading, content, null);
    }

    private LegendSection.SubSection createMethodInterpretationSubsection(int methodId) {
        String headingText = "▼ WHAT YOUR SCORES MEAN";
        SpannableString heading = new SpannableString(headingText);
        heading.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, headingText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        String contentText;
        switch (methodId) {
            case AppConstants.TrimpMethods.BANISTER:
                contentText =
                        "• Higher scores = greater cardiovascular stress\n" +
                                "• Exponential weighting gives more credit to high-intensity efforts\n" +
                                "• Valid for tracking training progression in endurance sports\n" +
                                "• Compare with RHR/HRV to assess recovery needs\n" +
                                "• Trends over weeks/months reflect fitness changes";
                break;

            case AppConstants.TrimpMethods.ITRIMP:
                contentText =
                        "• Individualized b coefficient reflects your lactate profile [Stagno et al., 2007]\n" +
                                "• Higher b values = steeper lactate response curve (b=3.5-4.0 = power/sprint athletes)\n" +
                                "• Lower b values = more gradual lactate rise (b=1.5-2.5 = endurance athletes)\n" +
                                "• Better reflects individual physiology than fixed coefficients\n" +
                                "• Validated in team sports (soccer, rugby)\n" +
                                "• Fitness-based default (1.5 → 4.0) is a heuristic; true individualization requires lactate testing";
                break;

            case AppConstants.TrimpMethods.CHENG:
                contentText =
                        "• Uses lactate threshold (LT) as physiological breakpoint\n" +
                                "• Linear below LT (aerobic dominance), exponential above LT (increasing anaerobic contribution)\n" +
                                "• May better reflect the transition between energy systems than continuous curves\n" +
                                "• LT estimated from fitness level (63% untrained → 88% elite of HRmax)\n" +
                                "• β coefficient (0.04-0.11) controls steepness above LT; higher β = steeper lactate rise\n" +
                                "• Particularly relevant for endurance athletes where LT is a key training marker";
                break;

            case AppConstants.TrimpMethods.PAI:
                contentText =
                        "• Only training load metric with quantified health outcomes\n" +
                                "• 100 PAI/week associated with significant mortality risk reduction\n" +
                                "• Rewards intensity: higher heart rate = faster points\n" +
                                "• 7-day expiration encourages consistency over sporadic exercise\n" +
                                "• Validated in general population, not just athletes";
                break;

            default:
                return null;
        }

        SpannableString content = new SpannableString(contentText);
        applyBasicFormatting(content);

        return new LegendSection.SubSection(heading, content, null);
    }

    private LegendSection.SubSection createMethodEvidenceSubsection(int methodId) {
        String headingText = "▼ EVIDENCE & VALIDATION";
        SpannableString heading = new SpannableString(headingText);
        heading.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, headingText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        String contentText;
        switch (methodId) {
            case AppConstants.TrimpMethods.BANISTER:
                contentText =
                        "Original validation:\n" +
                                "• Banister, E. W. (1991). Modeling elite athletic performance. In: Physiological Testing of the High-Performance Athlete, pp. 403-424.\n" +
                                "  - Study in elite runners (n=8) showed TRIMP correlated with performance changes (r=0.78)\n\n" +
                                "Sex-specific coefficients:\n" +
                                "• Morton, R. H. et al. (1990). Modeling human performance in running. Journal of Applied Physiology, 69(3), 1171-1177.\n" +
                                "  - Derived from empirical running performance data\n" +
                                "  - Females show different HR response at same relative intensity";
                break;

            case AppConstants.TrimpMethods.ITRIMP:
                contentText =
                        "Original development:\n" +
                                "• Stagno, K. M. et al. (2007). A modified TRIMP to quantify the in-season training load of elite soccer players. Journal of Sports Sciences, 25(6), 629-634.\n" +
                                "  - Study in elite youth soccer players (n=16) over competitive season\n" +
                                "  - iTRIMP correlated with changes in velocity at 2mmol/L lactate (r=0.67; p=0.04)\n" +
                                "  - Validated b coefficient range: 1.5-4.0\n\n" +
                                "Validation in other sports:\n" +
                                "• Akubat, I. et al. (2012). Methods of monitoring the training and match load... Journal of Sports Sciences, 30(14), 1473-1480.\n" +
                                "  - iTRIMP better reflected fitness changes than session-RPE";
                break;

            case AppConstants.TrimpMethods.CHENG:
                contentText =
                        "Theoretical foundation:\n" +
                                "• Cheng, B. et al. (1992). A new approach for the determination of the individual anaerobic threshold. International Journal of Sports Medicine, 13(5), 354-361.\n" +
                                "  - Developed LT breakpoint concept used in this formula\n\n" +
                                "LT-TRIMP synthesis:\n" +
                                "• This implementation combines Cheng's LT breakpoint with Banister's exponential weighting\n" +
                                "• Linear below LT (based on Mader et al., 1976 lactate kinetics)\n" +
                                "• Exponential above LT (based on Morton et al., 1990)";
                break;

            case AppConstants.TrimpMethods.PAI:
                contentText =
                        "HUNT Study validation:\n" +
                                "• Nes, B. M. et al. (2013). Personal Activity Intelligence (PAI): A new algorithm for monitoring physical activity. HUNT Study, n=39,298, 26.2 years follow-up.\n" +
                                "  - 38% reduced CVD mortality risk with 100 PAI/week\n" +
                                "  - 46% reduced all-cause mortality risk\n\n" +
                                "Clinical validation:\n" +
                                "• Kieffer, S. K. et al. (2021). Personal Activity Intelligence and mortality in patients with cardiovascular disease. The Lancet Regional Health - Europe, 8, 100162.\n" +
                                "  - Benefits persist in CVD patients (n=2,847)\n\n" +
                                "• Kieffer, S. K. et al. (2021). Personal Activity Intelligence and body weight. The Lancet Regional Health - Europe, 9, 100186.\n" +
                                "  - 50 PAI/week provides 60% of cardiovascular benefits";
                break;

            default:
                return null;
        }

        SpannableString content = new SpannableString(contentText);
        applyBasicFormatting(content);

        return new LegendSection.SubSection(heading, content, null);
    }

    private LegendSection.SubSection createMethodLimitationsSubsection(int methodId) {
        String headingText = "▼ LIMITATIONS";
        SpannableString heading = new SpannableString(headingText);
        heading.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, headingText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        String contentText;
        switch (methodId) {
            case AppConstants.TrimpMethods.BANISTER:
                contentText =
                        "• Fixed sex-specific coefficients may not fit all individuals\n" +
                                "• Primarily validated in endurance sports (running, cycling, rowing)\n" +
                                "• Requires accurate HRmax and HRrest - errors propagate\n" +
                                "• No breakpoint - may overestimate low-intensity contributions\n" +
                                "• Doesn't account for non-HR factors (muscle damage, psychological stress)";
                break;

            case AppConstants.TrimpMethods.ITRIMP:
                contentText =
                        "• Requires lactate testing for true individualization\n" +
                                "• Fitness-based default in this app is an estimate\n" +
                                "• Most validated in team sports, less in endurance\n" +
                                "• b coefficient estimation from fitness level not validated\n" +
                                "• Still requires accurate HRmax and HRrest";
                break;

            case AppConstants.TrimpMethods.CHENG:
                contentText =
                        "• LT estimated from fitness level (63% untrained → 88% elite of HRmax), not measured\n" +
                                "• β coefficient (0.04-0.11) controls exponential steepness; fitness-based default is heuristic\n" +
                                "• The formula structure was designed for this app - no direct validation studies exist for this specific implementation\n" +
                                "• 85%/105% LT boundaries are estimates from Gaesser & Poole (1986); individual thresholds vary\n" +
                                "• Requires accurate HRmax and HRrest — errors propagate\n" +
                                "• True individualization requires lactate testing for LT and β";
                break;

            case AppConstants.TrimpMethods.PAI:
                contentText =
                        "• This is NOT an official implementation of the commercial PAI algorithm\n" +
                                "• Official PAI is a patented, commercially licensed technology\n" +
                                "• Values will differ from official PAI devices\n" +
                                "• 7-day simple sum may not reflect physiological adaptation as well as EWMA\n" +
                                "• Calibration factor may need individual adjustment\n" +
                                "• Most validated in Nordic populations";
                break;

            default:
                return null;
        }

        SpannableString content = new SpannableString(contentText);
        applyBasicFormatting(content);

        return new LegendSection.SubSection(heading, content, null);
    }

    private LegendSection.SubSection createPaiImplementationSubsection() {
        String headingText = "▼ HOW THIS IMPLEMENTATION WORKS";
        SpannableString heading = new SpannableString(headingText);
        heading.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, headingText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        String contentText =
                "The official PAI algorithm is proprietary and its exact calculation is not publicly documented.\n" +
                        "Analysis of commercial implementations shows behavior that does not precisely match either a\n" +
                        "simple 7-day sum or a pure EWMA.\n\n" +
                        "This app uses a 7-day Exponentially Weighted Moving Average (EWMA):\n" +
                        "• Formula: EWMA = (today's load × λ) + (yesterday's EWMA × (1-λ)) with λ = 0.25\n" +
                        "• Gives greater weight to recent training, older days decay gradually\n" +
                        "• No abrupt \"cliff edge\" when points expire\n\n" +
                        "Why we chose EWMA:\n" +
                        "• Research shows EWMA more sensitive for detecting meaningful changes in training load\n" +
                        "  compared to simple rolling averages [Murray et al., 2017]\n" +
                        "• Better reflects physiological reality where recent training matters more\n" +
                        "• Validated in sports science for injury risk prediction\n\n" +
                        "What this means for your scores:\n" +
                        "• Your PAI values will differ from commercial implementations\n" +
                        "• This is expected and intentional - we prioritize scientific validity\n" +
                        "• Focus on your trends relative to your own baseline, not absolute numbers\n" +
                        "• The 100 PAI target still represents the evidence-based health outcome\n\n" +
                        "⚙️ Settings: PAI Settings";

        SpannableString content = new SpannableString(contentText);
        applyBasicFormatting(content);

        return new LegendSection.SubSection(heading, content, "pai");
    }

    // ============= SIMPLIFIED TRIMP LAYER SECTION =============

    private LegendSection createTrimpSection(int methodId) {
        String methodName = getMethodName(methodId);
        String titleText = "■■ TRAINING LOAD - " + methodName;
        SpannableString title = new SpannableString(titleText);
        title.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, titleText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        String locationHint = "  Top chart: TRIMP scores by zone • Bottom chart: Minutes per zone (see y-axis labels)";

        List<LegendSection.SubSection> subSections = new ArrayList<>();

        // SIMPLIFIED DETAILS subsection - no formula, focuses on chart
        subSections.add(createSimplifiedTrimpDetailsSubsection(methodId));

        return new LegendSection(title, subSections, locationHint);
    }

    private String getMethodName(int methodId) {
        switch (methodId) {
            case AppConstants.TrimpMethods.BANISTER: return "BANISTER TRIMP";
            case AppConstants.TrimpMethods.ITRIMP: return "ITRIMP";
            case AppConstants.TrimpMethods.CHENG: return "LT-TRIMP";
            case AppConstants.TrimpMethods.PAI: return "PAI";
            default: return "TRIMP";
        }
    }

    private LegendSection.SubSection createSimplifiedTrimpDetailsSubsection(int methodId) {
        String headingText = "▼ DAILY TRIMP BREAKDOWN";
        SpannableString heading = new SpannableString(headingText);
        heading.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, headingText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        int hrLt = (int) Math.round(settingsManager.getHrLt());

        // Calculate zone boundaries based on current LT
        int lowBoundary = (int)(hrLt * 0.85);
        int highBoundary = (int)(hrLt * 1.05);
        String zoneBoundaries = "Low: <" + lowBoundary + " bpm, Moderate: " + lowBoundary + "-" + highBoundary + " bpm, High: >" + highBoundary + " bpm";

        String contentText;
        String settingsAction;

        switch (methodId) {
            case AppConstants.TrimpMethods.BANISTER:
                contentText =
                        "Bars show your daily training load split by intensity zone:\n\n" +
                                "■ Green (low): Time in Zone 1 (<85% LT)\n" +
                                "   Builds aerobic base, enhances recovery capacity\n" +
                                "   Elite athletes spend ~80% of training here [Seiler & Tønnessen, 2009]\n\n" +
                                "■ Yellow (moderate): Time in Zone 2 (85-105% LT)\n" +
                                "   \"The gray zone\" - produces fatigue without proportional benefit\n" +
                                "   Excessive moderate training may impair adaptations [Esteve-Lanao et al., 2007]\n\n" +
                                "■ Red (high): Time in Zone 3 (>105% LT)\n" +
                                "   Maximal stimulus for VO2max and performance\n\n" +
                                "Current zone boundaries (based on 85%/105% of LT):\n" +
                                "• " + zoneBoundaries + "\n\n" +
                                "Note: These boundaries are estimates [Gaesser & Poole, 1986]. Individual thresholds may vary with training status.\n\n" +
                                "Top chart: TRIMP score points earned in each zone\n" +
                                "Bottom chart: Minutes spent in each zone (see y-axis)\n\n" +
                                "⚙️ Settings: Banister Settings";
                settingsAction = "banister";
                break;

            case AppConstants.TrimpMethods.ITRIMP:
                contentText =
                        "Bars show your daily training load split by intensity zone:\n\n" +
                                "■ Green (low): Time in Zone 1 (<85% LT)\n" +
                                "   Builds aerobic base\n\n" +
                                "■ Yellow (moderate): Time in Zone 2 (85-105% LT)\n" +
                                "   Threshold/tempo pace\n\n" +
                                "■ Red (high): Time in Zone 3 (>105% LT)\n" +
                                "   High-intensity stimulus\n\n" +
                                "Current zone boundaries (based on 85%/105% of LT):\n" +
                                "• " + zoneBoundaries + "\n\n" +
                                "Note: These boundaries are estimates [Gaesser & Poole, 1986]. Individual thresholds may vary with training status.\n\n" +
                                "Top chart: iTRIMP score points earned in each zone\n" +
                                "Bottom chart: Minutes spent in each zone (see y-axis)\n\n" +
                                "⚙️ Settings: iTRIMP Settings\n\n" +
                                "▼ UNDERSTANDING iTRIMP\n\n" +
                                "iTRIMP = duration × HRr × exp(b × HRr)\n" +
                                "where HRr = (HR - HRrest) / (HRmax - HRrest)\n\n" +
                                "b coefficient (range 1.5-4.0) controls how steeply load increases with heart rate [Stagno et al., 2007]:\n" +
                                "• b = 1.5-2.5: Gradual lactate rise — endurance-dominant athletes\n" +
                                "• b = 2.5-3.5: Moderate lactate response\n" +
                                "• b = 3.5-4.0: Steep lactate rise — power/sprint athletes\n\n" +
                                "Why exponential weighting? Higher heart rates produce disproportionately greater physiological stress. " +
                                "A 5-minute effort at 90% HRmax imposes more fatigue than 10 minutes at 70% HRmax. " +
                                "The exponential term captures this nonlinear relationship.\n\n" +
                                "Fitness-based default (1.5 → 4.0 across 0-100 fitness) is a heuristic. True individualization requires lactate testing.";
                settingsAction = "itrimp";
                break;

            case AppConstants.TrimpMethods.CHENG:
                contentText =
                        "Bars show your daily training load split by intensity zone:\n\n" +
                                "■ Green (low): Time in Zone 1 (<85% LT)\n" +
                                "   Aerobic development\n\n" +
                                "■ Yellow (moderate): Time in Zone 2 (85-105% LT)\n" +
                                "   Around lactate threshold\n\n" +
                                "■ Red (high): Time in Zone 3 (>105% LT)\n" +
                                "   Supra-threshold training\n\n" +
                                "Current zone boundaries (based on 85%/105% of LT):\n" +
                                "• " + zoneBoundaries + "\n\n" +
                                "Note: These boundaries are estimates [Gaesser & Poole, 1986]. Individual thresholds may vary with training status.\n\n" +
                                "Top chart: LT-TRIMP score points earned in each zone\n" +
                                "Bottom chart: Minutes spent in each zone (see y-axis)\n\n" +
                                "⚙️ Settings: LT-TRIMP Settings\n\n" +
                                "▼ UNDERSTANDING LT-TRIMP\n\n" +
                                "For HR ≤ LT (aerobic zone):\n" +
                                "TRIMP = 0.5 × (HR - HRrest) / (LT - HRrest)\n\n" +
                                "For HR > LT (anaerobic zone):\n" +
                                "TRIMP = 0.5 + sexFactor × ((HR - LT)/(HRmax - LT)) × exp(β × ((HR - LT)/(HRmax - LT)))\n\n" +
                                "The 0.5 factor ensures a smooth, continuous transition at lactate threshold:\n" +
                                "• At HR = LT, linear formula = 0.5\n" +
                                "• At HR = LT, exponential formula = 0.5\n\n" +
                                "Why LT as a breakpoint? At lactate threshold, the body shifts from predominantly aerobic to increasingly anaerobic metabolism. " +
                                "Below LT, fatigue accumulates linearly with HR. Above LT, fatigue accumulates exponentially [Mader et al., 1976].\n\n" +
                                "LT is estimated from fitness level (63% untrained → 88% elite of HRmax). β coefficient (0.04-0.11) controls exponential steepness above LT. " +
                                "Higher β = steeper lactate rise. Fitness-based defaults are heuristics—override if you have test results.";
                settingsAction = "lttrimp";
                break;

            case AppConstants.TrimpMethods.PAI:
                String paiMethod = settingsManager.getPaiMethod();
                String methodForDisplay;
                if ("banister".equals(paiMethod)) {
                    methodForDisplay = "Banister";
                } else if ("itrimp".equals(paiMethod)) {
                    methodForDisplay = "iTRIMP";
                } else {
                    methodForDisplay = "LT-TRIMP";
                }
                contentText =
                        "Bars show your daily PAI points split by intensity zone:\n\n" +
                                "■ Green (low): PAI from low-intensity activity\n" +
                                "■ Yellow (moderate): PAI from moderate-intensity activity\n" +
                                "■ Red (high): PAI from high-intensity activity\n\n" +
                                "Based on " + methodForDisplay + " TRIMP with calibration factor " +
                                df2.format(settingsManager.getPaiCalibration()) + "\n\n" +
                                "Current zone boundaries (based on 85%/105% of LT):\n" +
                                "• " + zoneBoundaries + "\n\n" +
                                "Note: These boundaries are estimates [Gaesser & Poole, 1986]. Individual thresholds may vary with training status.\n\n" +
                                "Top chart: PAI points earned in each zone\n" +
                                "Bottom chart: Minutes spent in each zone (see y-axis)\n\n" +
                                "⚙️ Settings: PAI Settings";
                settingsAction = "pai";
                break;

            default:
                return null;
        }

        SpannableString content = new SpannableString(contentText);
        applyZoneColors(content);
        applyBasicFormatting(content);

        return new LegendSection.SubSection(heading, content, settingsAction);
    }

    /**
     * Creates a subsection explaining how fitness level affects calculations across methods
     * This provides transparency about which parameters are estimated from fitness
     */
    private LegendSection.SubSection createFitnessUsageSubsection() {
        String headingText = "▼ HOW FITNESS LEVEL AFFECTS CALCULATIONS";
        SpannableString heading = new SpannableString(headingText);
        heading.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, headingText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        // Get current fitness level for context
        int fitness = settingsManager.getFitnessLevel();
        String fitnessLevelName = getFitnessLevelName(fitness);

        String contentText =
                "Your fitness level (" + fitness + "%, " + fitnessLevelName + ") is used to estimate several parameters. " +
                        "These are heuristics based on published ranges—override them if you have laboratory test results.\n\n" +

                        "iTRIMP:\n" +
                        "• b coefficient: " + getItrimpBForFitness(fitness) + " (range 1.5 → 4.0 across fitness levels) [Stagno et al., 2007 range]\n" +
                        "• Higher b = steeper exponential weighting, reflecting faster lactate accumulation\n\n" +

                        "LT-TRIMP (Cheng):\n" +
                        "• LT percentage of HRmax: " + getLtPercentForFitness(fitness) + "% (63% untrained → 88% elite, stepwise)\n" +
                        "• β coefficient: " + getChengBetaForFitness(fitness) + " (0.04 → 0.11 stepwise)\n" +
                        "• Higher β = steeper exponential curve above lactate threshold\n" +
                        "• Zone boundaries: 85% LT (low/moderate) and 105% LT (moderate/high) are estimates [Gaesser & Poole, 1986]\n\n" +

                        "Lactate Parameters (chart only, for visualization):\n" +
                        "• Resting lactate: " + getRestingLactateForFitness(fitness) + " mM (1.2 → 0.6 mM)\n" +
                        "• LT lactate: " + getLtLactateForFitness(fitness) + " mM (2.0 → 4.0 mM)\n" +
                        "• Max lactate: " + getMaxLactateForFitness(fitness) + " mM (6.0 → 12.0 mM)\n\n" +

                        "Why these estimates? Published research provides ranges for these parameters based on training status " +
                        "[Mader et al., 1976; Stagno et al., 2007; Jones & Carter, 2000]. The app uses your fitness level to " +
                        "select reasonable starting values within these ranges.\n\n" +

                        "What if you have lab test results? You can override these defaults in the method-specific settings:\n" +
                        "• iTRIMP Settings → b coefficient slider\n" +
                        "• LT-TRIMP Settings → β coefficient slider\n" +
                        "• LT is automatically calculated from HRmax and fitness; if you have a measured LT, adjust fitness until the estimated LT matches your measured value\n\n" +

                        "⚙️ Settings: Global Settings, iTRIMP Settings, LT-TRIMP Settings";

        SpannableString content = new SpannableString(contentText);
        applyBasicFormatting(content);

        return new LegendSection.SubSection(heading, content, "global");
    }

    /**
     * Get descriptive fitness level name
     */
    private String getFitnessLevelName(int fitness) {
        if (fitness < 25) return "Untrained";
        if (fitness < 50) return "Recreational";
        if (fitness < 75) return "Trained";
        return "Elite";
    }

    /**
     * Get iTRIMP b coefficient for given fitness level (linear interpolation)
     */
    private String getItrimpBForFitness(int fitness) {
        double b = 1.5 + (fitness / 100.0) * 2.5;
        return df2.format(b);
    }

    /**
     * Get LT percentage of HRmax for given fitness level (stepwise)
     */
    private String getLtPercentForFitness(int fitness) {
        double ltPercent;
        if (fitness < 25) ltPercent = 63.0;
        else if (fitness < 50) ltPercent = 75.0;
        else if (fitness < 75) ltPercent = 82.0;
        else ltPercent = 88.0;
        return df1.format(ltPercent);
    }

    /**
     * Get Cheng β coefficient for given fitness level (stepwise)
     */
    private String getChengBetaForFitness(int fitness) {
        double beta;
        if (fitness < 25) beta = 0.04;
        else if (fitness < 50) beta = 0.06;
        else if (fitness < 75) beta = 0.085;
        else beta = 0.11;
        return df3.format(beta);
    }

    /**
     * Get resting lactate for given fitness level (continuous interpolation)
     */
    private String getRestingLactateForFitness(int fitness) {
        double lactate;
        if (fitness < 33) {
            lactate = 1.2 - (fitness / 33.0) * 0.6;
        } else if (fitness < 67) {
            lactate = 1.0 - ((fitness - 33) / 34.0) * 0.2;
        } else {
            lactate = 0.8 - ((fitness - 67) / 33.0) * 0.2;
        }
        return df2.format(Math.max(0.6, Math.min(1.2, lactate)));
    }

    /**
     * Get LT lactate for given fitness level (continuous interpolation)
     */
    private String getLtLactateForFitness(int fitness) {
        double lactate;
        if (fitness < 33) {
            lactate = 2.0 + (fitness / 33.0) * 0.5;
        } else if (fitness < 67) {
            lactate = 2.5 + ((fitness - 33) / 34.0) * 0.5;
        } else {
            lactate = 3.0 + ((fitness - 67) / 33.0) * 1.0;
        }
        return df2.format(Math.min(4.0, lactate));
    }

    /**
     * Get max lactate for given fitness level (continuous interpolation)
     */
    private String getMaxLactateForFitness(int fitness) {
        double lactate;
        if (fitness < 33) {
            lactate = 6.0 + (fitness / 33.0) * 2.0;
        } else if (fitness < 67) {
            lactate = 8.0 + ((fitness - 33) / 34.0) * 2.0;
        } else {
            lactate = 10.0 + ((fitness - 67) / 33.0) * 2.0;
        }
        return df2.format(Math.min(12.0, lactate));
    }

    // ============= SIMPLIFIED 7-DAY SECTION =============

    private LegendSection createSevenDaySection(int methodId) {
        String methodDisplay = (methodId == AppConstants.TrimpMethods.PAI) ? "PAI" : "EWMA";
        int window = settingsManager.getAcwrAcuteWindow();
        String windowText = (methodId == AppConstants.TrimpMethods.PAI) ? "7d" : window + "d";
        String titleText = "■■ ROLLING 7-DAY LOAD - " + methodDisplay + " " + windowText;
        SpannableString title = new SpannableString(titleText);
        title.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, titleText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        double lambda = 2.0 / (window + 1.0);
        String locationHint = methodId == AppConstants.TrimpMethods.PAI
                ? "  Top chart: 7-day PAI sum • Bottom chart: 7-day time sum in minutes (see y-axis)"
                : "  Top chart: EWMA-" + window + "d scores (λ=" + df3.format(lambda) + ") • Bottom chart: 7-day time sum in minutes (see y-axis)";

        List<LegendSection.SubSection> subSections = new ArrayList<>();

        // SIMPLIFIED DETAILS subsection - focuses on chart, not formulas
        subSections.add(createSimplifiedSevenDayDetailsSubsection(methodId));

        return new LegendSection(title, subSections, locationHint);
    }

    private LegendSection.SubSection createSimplifiedSevenDayDetailsSubsection(int methodId) {
        String headingText = "▼ 7-DAY BREAKDOWN";
        SpannableString heading = new SpannableString(headingText);
        heading.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, headingText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        int acuteWindow = settingsManager.getAcwrAcuteWindow();
        double lambda = 2.0 / (acuteWindow + 1.0);

        String contentText;
        String settingsAction;

        if (methodId == AppConstants.TrimpMethods.PAI) {
            String paiMethod = settingsManager.getPaiMethod();
            String methodForDisplay;
            if ("banister".equals(paiMethod)) {
                methodForDisplay = "Banister";
            } else if ("itrimp".equals(paiMethod)) {
                methodForDisplay = "iTRIMP";
            } else {
                methodForDisplay = "LT-TRIMP";
            }

            contentText =
                    "TOP CHART (PAI scores): 7-day EWMA (λ=0.25)\n" +
                            "• Bars show EWMA of PAI points accumulated over last 7 days, by zone\n" +
                            "• Recent days weighted more heavily; older days decay gradually\n" +
                            "• Solid red line: 100 PAI goal (evidence-based health target)\n" +
                            "  Derived from " + methodForDisplay + " TRIMP with calibration, smoothed over 7 days\n\n" +
                            "BOTTOM CHART (time): Simple 7-day sum of minutes in each zone\n" +
                            "• Green/Yellow/Red = time in low/moderate/high zones\n" +
                            "• See y-axis for hour values";

            if (settingsManager.getShowPaiTimeLine()) {
                contentText += "\n• Dashed red line: Time to 100 PAI (estimated hours per week needed to reach goal)";
            }

            contentText += "\n\n" +
                    "Interpretation:\n" +
                    "• 100 PAI/week is the evidence-based health target [Nes et al., 2017]\n" +
                    "• Bottom chart shows your actual training volume distribution\n";

            if (settingsManager.getShowPaiTimeLine()) {
                contentText += "• The dashed red line helps gauge if you're on track this week\n";
            }

            contentText += "\n⚙️ Settings: PAI Settings";
            settingsAction = "pai";

        } else {
            contentText =
                    "TOP CHART (EWMA scores): Weighted average giving more importance to recent days\n" +
                            "• Formula: EWMA = (today's load × λ) + (yesterday's EWMA × (1-λ))\n" +
                            "• λ = " + df3.format(lambda) + " (based on your " + acuteWindow + "-day acute window)\n" +
                            "• Bars show EWMA scores by zone\n\n" +
                            "BOTTOM CHART (time): Simple 7-day sum of minutes in each zone\n" +
                            "• Green/Yellow/Red = time in low/moderate/high zones\n" +
                            "• See y-axis for minute values\n\n" +
                            "Interpretation:\n" +
                            "• EWMA more sensitive for detecting meaningful changes [Murray et al., 2017]\n" +
                            "• Compare both charts to see how intensity distribution affects your load\n\n" +
                            "⚙️ Settings: ACWR Settings";
            settingsAction = "acwr";
        }

        SpannableString content = new SpannableString(contentText);
        applyZoneColors(content);
        applyBasicFormatting(content);

        return new LegendSection.SubSection(heading, content, settingsAction);
    }

    // ============= ACWR/POL SECTIONS =============

    private List<LegendSection> createAcwrPolSections() {
        List<LegendSection> sections = new ArrayList<>();

        String titleText = "■■ ACWR & POLARIZED METRICS";
        SpannableString title = new SpannableString(titleText);
        title.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, titleText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        String locationHint = "  Top chart (ACWR): Background zones • Blue line: ACWR value • Bottom chart: Polarized metrics (blue/colored lines)";

        List<LegendSection.SubSection> subSections = new ArrayList<>();

        subSections.add(createWhatIsAcwrSubsection());
        subSections.add(createAcwrDetailsSubsection());
        subSections.add(createPolarizedScoreSubsection());
        subSections.add(createZoneAchievementSubsection());
        subSections.add(createAcwrEvidenceSubsection());

        sections.add(new LegendSection(title, subSections, locationHint));

        return sections;
    }

    private LegendSection.SubSection createWhatIsAcwrSubsection() {
        String headingText = "▼ WHAT IS ACWR?";
        SpannableString heading = new SpannableString(headingText);
        heading.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, headingText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        String contentText =
                "Acute:Chronic Workload Ratio (ACWR) compares recent training load to your historical baseline:\n\n" +
                        "• Acute load: EWMA of last N days (your acute window)\n" +
                        "• Chronic load: EWMA of last M days (your chronic window)\n" +
                        "• ACWR = acuteEWMA / chronicEWMA\n\n" +
                        "Research findings:\n" +
                        "• ACWR >1.5 associated with 2-4× increased injury risk [Gabbett, 2016]\n" +
                        "• ACWR 0.8-1.3 = \"sweet spot\" for adaptation with minimal risk [Gabbett, 2016]\n" +
                        "• EWMA-based ACWR more sensitive than rolling averages (AUC 0.71 vs 0.64) [Murray et al., 2017]\n\n" +
                        "Critical perspectives:\n" +
                        "• Predictive validity varies by sport and population [Griffin et al., 2021]\n" +
                        "• Some researchers question mathematical coupling [Lolli et al., 2019]\n" +
                        "• Best used as part of holistic monitoring, not in isolation [Impellizzeri et al., 2020]";

        SpannableString content = new SpannableString(contentText);
        applyBasicFormatting(content);

        return new LegendSection.SubSection(heading, content, null);
    }

    private LegendSection.SubSection createAcwrDetailsSubsection() {
        String headingText = "▼ ACWR";
        SpannableString heading = new SpannableString(headingText);
        heading.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, headingText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        int acuteWindow = settingsManager.getAcwrAcuteWindow();
        int chronicWindow = settingsManager.getAcwrChronicWindow();
        double lambdaAcute = 2.0 / (acuteWindow + 1.0);
        double lambdaChronic = 2.0 / (chronicWindow + 1.0);
        String couplingMode = settingsManager.getAcwrCouplingMode();

        String contentText =
                "• Acute window: " + acuteWindow + " days (λ = " + df3.format(lambdaAcute) + ")\n" +
                        "• Chronic window: " + chronicWindow + " days (λ = " + df3.format(lambdaChronic) + ")\n" +
                        "• Coupling mode: " + couplingMode + "\n\n" +
                        "Background shading:\n" +
                        "■ Green band: 0.8-1.3 \"sweet spot\" - optimal loading\n" +
                        "■ Above 1.3: Increased injury risk zone\n" +
                        "■ Below 0.8: Possible under-training\n\n" +
                        "Blue line: Your daily ACWR value\n\n" +
                        "Interpretation:\n" +
                        "• Values consistently >1.5 warrant attention to recovery\n" +
                        "• Optimal range may be sport-specific - experiment to find yours\n" +
                        "• Use trends over 2-3 weeks, not single-day values\n\n" +
                        "⚙️ Settings: ACWR Settings";

        SpannableString content = new SpannableString(contentText);
        applyZoneColors(content);
        applyBasicFormatting(content);

        return new LegendSection.SubSection(heading, content, "acwr");
    }

    private LegendSection.SubSection createPolarizedScoreSubsection() {
        String headingText = "▼ POLARIZED SCORE";
        SpannableString heading = new SpannableString(headingText);
        heading.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, headingText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        double targetLow = settingsManager.getPolarizedTargetLow();
        double targetMod = settingsManager.getPolarizedTargetModerate();
        double targetHigh = settingsManager.getPolarizedTargetHigh();

        String contentText =
                "Blue line shows how closely your training matches your target distribution:\n\n" +
                        "• Formula: Score = 100 - (deviation below targets only)\n" +
                        "• Only penalizes when actual % is BELOW target (exceeding is fine)\n" +
                        "• Range: 0-100, higher = closer to target distribution\n\n" +
                        "Your current targets:\n" +
                        "• Low zone: " + df1.format(targetLow) + "%\n" +
                        "• Moderate zone: " + df1.format(targetMod) + "%\n" +
                        "• High zone: " + df1.format(targetHigh) + "%\n\n" +
                        "Interpretation:\n" +
                        "• 100 = perfect match to your polarized targets\n" +
                        "• Scores drop when you spend too little time in any zone\n" +
                        "• Use to guide training focus toward weak zones\n" +
                        "• Based on Seiler's research on elite endurance athletes\n\n" +
                        "⚙️ Settings: Polarized Targets";

        SpannableString content = new SpannableString(contentText);
        applyBasicFormatting(content);

        return new LegendSection.SubSection(heading, content, "polarized");
    }

    private LegendSection.SubSection createZoneAchievementSubsection() {
        String headingText = "▼ ZONE ACHIEVEMENT";
        SpannableString heading = new SpannableString(headingText);
        heading.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, headingText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        double targetLow = settingsManager.getPolarizedTargetLow();
        double targetMod = settingsManager.getPolarizedTargetModerate();
        double targetHigh = settingsManager.getPolarizedTargetHigh();

        String contentText =
                "Colored lines show % of zone targets achieved:\n\n" +
                        "■ Green line: % of LOW zone target (" + df1.format(targetLow) + "%) achieved\n" +
                        "■ Yellow line: % of MODERATE zone target (" + df1.format(targetMod) + "%) achieved\n" +
                        "■ Red line: % of HIGH zone target (" + df1.format(targetHigh) + "%) achieved\n\n" +
                        "Formula: achievement% = min(100, (actual minutes / target minutes) × 100)\n" +
                        "where target minutes = total time × (target% / 100)\n\n" +
                        "TRIMP mode: Shows daily achievement\n" +
                        "7-day mode: Shows rolling 7-day average\n\n" +
                        "Interpretation:\n" +
                        "• 100% = met or exceeded target for that zone\n" +
                        "• Values <100% indicate which zones need more focus\n" +
                        "• Helps identify training imbalances\n" +
                        "• Green line often hardest to maintain (requires volume)\n\n" +
                        "⚙️ Settings: Polarized Targets";

        SpannableString content = new SpannableString(contentText);
        applyZoneColors(content);
        applyBasicFormatting(content);

        return new LegendSection.SubSection(heading, content, "polarized");
    }

    private LegendSection.SubSection createAcwrEvidenceSubsection() {
        String headingText = "▼ EVIDENCE";
        SpannableString heading = new SpannableString(headingText);
        heading.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, headingText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        String contentText =
                "ACWR foundation:\n" +
                        "• Banister et al. (1975) - fitness-fatigue model theoretical basis\n\n" +
                        "EWMA validation:\n" +
                        "• Murray, N. B. et al. (2017). Calculating acute:chronic workload ratios using exponentially weighted moving averages provides a more sensitive indicator of injury likelihood than rolling averages. British Journal of Sports Medicine, 51(9), 749-754.\n" +
                        "  - Compared EWMA to rolling averages in rugby (n=28)\n" +
                        "  - EWMA more sensitive (AUC 0.71 vs 0.64)\n\n" +
                        "Window selection:\n" +
                        "• Griffin, A. et al. (2021). The association between the acute:chronic workload ratio and injury and its application in team sports: A systematic review. British Journal of Sports Medicine, 55(3), 145-152.\n" +
                        "  - Systematic review of 129,448 training loads\n" +
                        "  - Found 3:14 day windows optimal for rugby, but 7:28 most studied overall\n" +
                        "  - Window selection should be sport-specific\n\n" +
                        "Injury risk thresholds:\n" +
                        "• Gabbett, T. J. (2016). The training—injury prevention paradox: should athletes be training smarter and harder? British Journal of Sports Medicine, 50(5), 273-280.\n" +
                        "  - Meta-analysis of 373 athletes\n" +
                        "  - ACWR >1.5 increased injury risk 2-4×\n\n" +
                        "Critical perspectives:\n" +
                        "• Impellizzeri, F. M. et al. (2020). The acute:chronic workload ratio—myth or magic? International Journal of Sports Physiology and Performance, 15(6), 753-754.\n" +
                        "  - Questions predictive validity in some contexts\n" +
                        "  - Emphasizes need for individualization\n\n" +
                        "• Lolli, L. et al. (2019). Mathematical coupling in the acute:chronic workload ratio. British Journal of Sports Medicine, 53(20), 1313-1314.\n" +
                        "  - Raised concerns about mathematical coupling\n" +
                        "  - Uncoupled option in settings addresses this";

        SpannableString content = new SpannableString(contentText);
        applyBasicFormatting(content);

        return new LegendSection.SubSection(heading, content, null);
    }

    // ============= RHR SECTION =============

    private LegendSection createRhrSection() {
        String titleText = "■■ RESTING HEART RATE (RHR)";
        SpannableString title = new SpannableString(titleText);
        title.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, titleText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        String locationHint = "  Top chart only: ● Daily values • Solid/dashed lines: EWMA trends • Dotted red: Warning threshold";

        List<LegendSection.SubSection> subSections = new ArrayList<>();

        subSections.add(createWhatIsRhrSubsection());
        subSections.add(createRhrDetailsSubsection());
        subSections.add(createRhrCombinedSubsection());
        subSections.add(createRhrEvidenceSubsection());

        return new LegendSection(title, subSections, locationHint);
    }

    private LegendSection.SubSection createWhatIsRhrSubsection() {
        String headingText = "▼ WHAT IS RHR?";
        SpannableString heading = new SpannableString(headingText);
        heading.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, headingText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        String contentText =
                "Resting Heart Rate is your heart rate during stable sleep - a key recovery indicator.\n\n" +
                        "Research shows RHR correlates with:\n" +
                        "• Cardiovascular fitness (↓ with training) [Cornelissen & Fagard, 2005]\n" +
                        "• Mortality risk (↑ RHR = ↑ risk) [Jensen et al., 2013]\n" +
                        "• Overtraining status (sustained +5 bpm) [Meeusen et al., 2013]\n" +
                        "• Recovery quality (↓ after good recovery)";

        SpannableString content = new SpannableString(contentText);
        applyBasicFormatting(content);

        return new LegendSection.SubSection(heading, content, null);
    }

    private LegendSection.SubSection createRhrDetailsSubsection() {
        String headingText = "▼ DETAILS";
        SpannableString heading = new SpannableString(headingText);
        heading.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, headingText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        int startHour = settingsManager.getSleepStartHour();
        int startMinute = settingsManager.getSleepStartMinute();
        int endHour = settingsManager.getSleepEndHour();
        int endMinute = settingsManager.getSleepEndMinute();
        int acuteWindow = settingsManager.getRhrHrvAcuteWindow();
        int chronicWindow = settingsManager.getRhrHrvChronicWindow();
        double lambdaAcute = 2.0 / (acuteWindow + 1.0);
        double lambdaChronic = 2.0 / (chronicWindow + 1.0);
        String recoverySource = settingsManager.getRecoveryDataSource();

        String contentText =
                "Daily value (●): 5th-15th percentile of HR during sleep window\n" +
                        "• Sleep window: " + formatTime(startHour, startMinute) + " - " + formatTime(endHour, endMinute) + "\n" +
                        "• Percentile adapts to data quantity: 300+ readings → 5th, <75 → 15th\n" +
                        "• Data source: " + ("always_all".equals(recoverySource) ? "All devices combined" : "Same as training device") + "\n\n" +
                        "Trend lines (EWMA):\n" +
                        "• Solid line: " + chronicWindow + "-day baseline (chronic, λ=" + df3.format(lambdaChronic) + ")\n" +
                        "• Dashed line: " + acuteWindow + "-day trend (acute, λ=" + df3.format(lambdaAcute) + ")\n" +
                        "• Dotted red line: Warning threshold (baseline +5 bpm)\n\n" +
                        "Interpretation:\n" +
                        "• Long-term ↓ (weeks): Cardiovascular fitness improving [Cornelissen & Fagard, 2005]\n" +
                        "• Sudden ↑ (2-3 days): Possible illness, poor sleep, or stress\n" +
                        "• Gradual ↑ (1-2 weeks): May indicate accumulated training fatigue\n" +
                        "• Sustained +5 bpm above baseline: Possible overreaching [Meeusen et al., 2013]\n\n" +
                        "⚙️ Settings: Sleep Settings, Global Settings";

        SpannableString content = new SpannableString(contentText);
        applyBasicFormatting(content);

        return new LegendSection.SubSection(heading, content, "sleep");
    }

    private LegendSection.SubSection createRhrCombinedSubsection() {
        String headingText = "▼ COMBINED WITH HRV";
        SpannableString heading = new SpannableString(headingText);
        heading.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, headingText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        String contentText =
                "RHR and HRV together provide a comprehensive picture of recovery:\n\n" +
                        "• RHR ↓ + HRV ↑ : Positive adaptation\n" +
                        "  Cardiovascular fitness improving, recovery capacity enhanced\n" +
                        "  [Stanley et al., 2013] - parasympathetic reactivation after training\n\n" +
                        "• RHR ↑ + HRV ↓ : Sympathetic dominance\n" +
                        "  Possible accumulated fatigue, inadequate recovery, or stress\n" +
                        "  [Plews et al., 2013] - marker of functional overreaching\n\n" +
                        "• RHR stable + HRV ↓ : Isolated parasympathetic withdrawal\n" +
                        "  May indicate mental stress or early fatigue without cardiovascular load\n" +
                        "  [Buchheit, 2014] - HRV more sensitive to non-training stressors\n\n" +
                        "• RHR ↑ + HRV stable : Possible hydration issues, caffeine, or minor illness\n" +
                        "  [Atha, 1984] - external factors affecting baseline heart rate";

        SpannableString content = new SpannableString(contentText);
        applyBasicFormatting(content);

        return new LegendSection.SubSection(heading, content, null);
    }

    private LegendSection.SubSection createRhrEvidenceSubsection() {
        String headingText = "▼ EVIDENCE";
        SpannableString heading = new SpannableString(headingText);
        heading.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, headingText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        String contentText =
                "RHR as health marker:\n" +
                        "• Jensen, M. T. et al. (2013). Elevated resting heart rate, physical fitness and all-cause mortality. Heart, 99(12), 882-887.\n" +
                        "  - HUNT study (n=21,798), each 10 bpm increase associated with 16% higher mortality\n\n" +
                        "Sleep window validity:\n" +
                        "• Task Force of the European Society of Cardiology (1996). Heart rate variability: standards of measurement. European Heart Journal, 17(3), 354-381.\n" +
                        "  - Recommends stable nighttime measurements for accurate RHR/HRV\n\n" +
                        "EWMA for RHR:\n" +
                        "• Plews, D. J. et al. (2013). Heart rate variability in athletes: a meta-analysis. Sports Medicine, 43(5), 379-394.\n" +
                        "  - Found EWMA more sensitive for detecting training-induced changes than rolling averages\n\n" +
                        "Overtraining threshold:\n" +
                        "• Meeusen, R. et al. (2013). Prevention, diagnosis, and treatment of the overtraining syndrome. European Journal of Sport Science, 13(1), 1-24.\n" +
                        "  - Consensus statement: sustained +5 bpm indicates overreaching\n\n" +
                        "Factors affecting RHR:\n" +
                        "• Fitness level (↓ with training) [Cornelissen & Fagard, 2005]\n" +
                        "• Hydration status (↑ when dehydrated)\n" +
                        "• Caffeine, alcohol, stress (↑)\n" +
                        "• Ambient temperature (↑ in heat)\n\n" +
                        "Limitations:\n" +
                        "• Requires consistent sleep schedule\n" +
                        "• Affected by illness even before symptoms appear\n" +
                        "• Individual variation means trends matter more than absolute values";

        SpannableString content = new SpannableString(contentText);
        applyBasicFormatting(content);

        return new LegendSection.SubSection(heading, content, null);
    }

    // ============= HRV SECTION =============

    private LegendSection createHrvSection() {
        String titleText = "■■ HEART RATE VARIABILITY (HRV)";
        SpannableString title = new SpannableString(titleText);
        title.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, titleText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        String locationHint = "  Top chart only: □ Daily values • Solid/dashed lines: EWMA trends • Dotted red: Warning threshold";

        List<LegendSection.SubSection> subSections = new ArrayList<>();

        subSections.add(createWhatIsHrvSubsection());
        subSections.add(createHrvDetailsSubsection());
        subSections.add(createHrvCombinedWithRhrSubsection());
        subSections.add(createHrvEvidenceSubsection());

        return new LegendSection(title, subSections, locationHint);
    }

    private LegendSection.SubSection createWhatIsHrvSubsection() {
        String headingText = "▼ WHAT IS HRV?";
        SpannableString heading = new SpannableString(headingText);
        heading.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, headingText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        String contentText =
                "Heart Rate Variability measures the variation in time between consecutive heartbeats.\n" +
                        "Higher HRV indicates a more responsive, adaptable nervous system.\n\n" +
                        "This app uses RMSSD (Root Mean Square of Successive Differences):\n" +
                        "• The standard time-domain HRV metric in clinical settings [Task Force, 1996]\n" +
                        "• Reflects parasympathetic (vagus nerve) activity\n" +
                        "• More suitable for daily monitoring than frequency-domain metrics [Buchheit, 2014]\n\n" +
                        "Research shows HRV correlates with:\n" +
                        "• Recovery status [Plews et al., 2013]\n" +
                        "• Readiness to perform [Stanley et al., 2013]\n" +
                        "• Overtraining risk [Meeusen et al., 2013]";

        SpannableString content = new SpannableString(contentText);
        applyBasicFormatting(content);

        return new LegendSection.SubSection(heading, content, null);
    }

    private LegendSection.SubSection createHrvDetailsSubsection() {
        String headingText = "▼ DETAILS";
        SpannableString heading = new SpannableString(headingText);
        heading.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, headingText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        int startHour = settingsManager.getSleepStartHour();
        int startMinute = settingsManager.getSleepStartMinute();
        int endHour = settingsManager.getSleepEndHour();
        int endMinute = settingsManager.getSleepEndMinute();
        int acuteWindow = settingsManager.getRhrHrvAcuteWindow();
        int chronicWindow = settingsManager.getRhrHrvChronicWindow();
        double lambdaAcute = 2.0 / (acuteWindow + 1.0);
        double lambdaChronic = 2.0 / (chronicWindow + 1.0);
        String recoverySource = settingsManager.getRecoveryDataSource();

        String contentText =
                "Daily value (□): Average RMSSD during sleep window\n" +
                        "• Sleep window: " + formatTime(startHour, startMinute) + " - " + formatTime(endHour, endMinute) + "\n" +
                        "• Minimum 5 readings required for valid daily value\n" +
                        "• Data source: " + ("always_all".equals(recoverySource) ? "All devices combined" : "Same as training device") + "\n\n" +
                        "Trend lines (EWMA):\n" +
                        "• Solid line: " + chronicWindow + "-day baseline (chronic, λ=" + df3.format(lambdaChronic) + ")\n" +
                        "• Dashed line: " + acuteWindow + "-day trend (acute, λ=" + df3.format(lambdaAcute) + ")\n" +
                        "• Dotted red line: Warning threshold (baseline -10%)\n\n" +
                        "Interpretation:\n" +
                        "• Long-term ↑ (weeks): Improving recovery capacity\n" +
                        "• Day-to-day 10-20% fluctuation: Normal variation [Buchheit, 2014]\n" +
                        "• Consistent ↓ (7+ days): May indicate inadequate recovery\n" +
                        "• Sudden 30-40% ↓: Possible illness onset or extreme fatigue\n\n" +
                        "⚙️ Settings: Sleep Settings, Global Settings";

        SpannableString content = new SpannableString(contentText);
        applyBasicFormatting(content);

        return new LegendSection.SubSection(heading, content, "sleep");
    }

    private LegendSection.SubSection createHrvCombinedWithRhrSubsection() {
        String headingText = "▼ COMBINED WITH RHR";
        SpannableString heading = new SpannableString(headingText);
        heading.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, headingText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        String contentText =
                "RHR and HRV together provide a comprehensive picture of recovery:\n\n" +
                        "• RHR ↓ + HRV ↑ : Positive adaptation\n" +
                        "  Cardiovascular fitness improving, recovery capacity enhanced\n" +
                        "  [Stanley et al., 2013] - parasympathetic reactivation after training\n\n" +
                        "• RHR ↑ + HRV ↓ : Sympathetic dominance\n" +
                        "  Possible accumulated fatigue, inadequate recovery, or stress\n" +
                        "  [Plews et al., 2013] - marker of functional overreaching\n\n" +
                        "• RHR stable + HRV ↓ : Isolated parasympathetic withdrawal\n" +
                        "  May indicate mental stress or early fatigue without cardiovascular load\n" +
                        "  [Buchheit, 2014] - HRV more sensitive to non-training stressors\n\n" +
                        "• RHR ↑ + HRV stable : Possible hydration issues, caffeine, or minor illness\n" +
                        "  [Atha, 1984] - external factors affecting baseline heart rate";

        SpannableString content = new SpannableString(contentText);
        applyBasicFormatting(content);

        return new LegendSection.SubSection(heading, content, null);
    }

    private LegendSection.SubSection createHrvEvidenceSubsection() {
        String headingText = "▼ EVIDENCE";
        SpannableString heading = new SpannableString(headingText);
        heading.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, headingText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        String contentText =
                "HRV standards:\n" +
                        "• Task Force of the European Society of Cardiology (1996). Heart rate variability: standards of measurement. European Heart Journal, 17(3), 354-381.\n" +
                        "  - Established RMSSD as preferred time-domain metric\n" +
                        "  - Defined measurement standards still used today\n\n" +
                        "HRV in athletes:\n" +
                        "• Plews, D. J. et al. (2013). Heart rate variability in athletes: a meta-analysis. Sports Medicine, 43(5), 379-394.\n" +
                        "  - Meta-analysis showing 3-4 days provide stable average\n" +
                        "  - 10-20% drop from baseline may indicate accumulated fatigue\n\n" +
                        "HRV monitoring:\n" +
                        "• Buchheit, M. (2014). Monitoring training status with HRV. International Journal of Sports Physiology and Performance, 9(5), 744-754.\n" +
                        "  - Practical guidelines for daily HRV monitoring\n" +
                        "  - HRV more sensitive to non-training stressors than RHR\n\n" +
                        "Recovery and readiness:\n" +
                        "• Stanley, J. et al. (2013). Cardiac parasympathetic reactivation following exercise: implications for training prescription. Sports Medicine, 43(12), 1259-1277.\n" +
                        "  - HRV reflects parasympathetic reactivation after training\n\n" +
                        "Factors affecting HRV:\n" +
                        "• Fitness level (↑ with training) [Sandercock et al., 2005]\n" +
                        "• Sleep quality (↓ with poor sleep) [Jackowska et al., 2012]\n" +
                        "• Alcohol (↓ for 24-48h) [Romanowicz et al., 2011]\n" +
                        "• Psychological stress (↓) [Chandola et al., 2010]\n\n" +
                        "Limitations:\n" +
                        "• High day-to-day variability requires trend analysis\n" +
                        "• Affected by many non-training factors\n" +
                        "• Requires consistent measurement conditions";

        SpannableString content = new SpannableString(contentText);
        applyBasicFormatting(content);

        return new LegendSection.SubSection(heading, content, null);
    }

    // ============= HELPER METHODS FOR THRESHOLDS =============

    private String getThresholdTypeForMethod(int methodId) {
        switch (methodId) {
            case AppConstants.TrimpMethods.BANISTER:
                return settingsManager.getTrimpThresholdMethod1();
            case AppConstants.TrimpMethods.ITRIMP:
                return settingsManager.getTrimpThresholdMethod2();
            case AppConstants.TrimpMethods.CHENG:
                return settingsManager.getTrimpThresholdMethod3();
            case AppConstants.TrimpMethods.PAI:
                return settingsManager.getTrimpThresholdMethod4();
            default:
                return AppConstants.TrimpThresholdTypes.HRREST;
        }
    }

    private int calculateThresholdBpm(String thresholdType, int hrRest, int hrMax) {
        switch (thresholdType) {
            case AppConstants.TrimpThresholdTypes.HRMAX_50:
                return (int) Math.round(hrMax * 0.5);
            case AppConstants.TrimpThresholdTypes.HRR_50:
                return hrRest + (int) Math.round((hrMax - hrRest) * 0.5);
            case AppConstants.TrimpThresholdTypes.HRREST:
            default:
                return hrRest;
        }
    }

    private String getThresholdDisplayName(String thresholdType) {
        switch (thresholdType) {
            case AppConstants.TrimpThresholdTypes.HRMAX_50:
                return "50% of HRmax";
            case AppConstants.TrimpThresholdTypes.HRR_50:
                return "50% of HRR";
            case AppConstants.TrimpThresholdTypes.HRREST:
            default:
                return "Resting HR";
        }
    }

    private String getThresholdExplanation(String thresholdType) {
        switch (thresholdType) {
            case AppConstants.TrimpThresholdTypes.HRMAX_50:
                return "Based on Edwards' five-zone model (1993). Provides moderate filtering - light activities won't contribute.";
            case AppConstants.TrimpThresholdTypes.HRR_50:
                return "Based on Karvonen's heart rate reserve method (1957). Personalizes filtering to your fitness level.";
            case AppConstants.TrimpThresholdTypes.HRREST:
            default:
                return "Based on Banister's original formulation (1991). Most sensitive - counts all daily activities.";
        }
    }

    // ============= HELPER METHODS =============

    private void applyBasicFormatting(SpannableString text) {
        // Apply bold to bullet points and section headers within content
        String fullText = text.toString();

        // Find bullet points and make them bold
        int index = 0;
        while ((index = fullText.indexOf("•", index)) != -1) {
            text.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), index, index + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            index++;
        }
    }

    private void applyZoneColors(SpannableString text) {
        String fullText = text.toString();

        // Color the zone indicators
        int index = 0;
        while ((index = fullText.indexOf("■ Green", index)) != -1) {
            text.setSpan(new ForegroundColorSpan(colorGreen), index, index + 7, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            index += 7;
        }

        index = 0;
        while ((index = fullText.indexOf("■ Yellow", index)) != -1) {
            text.setSpan(new ForegroundColorSpan(colorYellow), index, index + 8, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            index += 8;
        }

        index = 0;
        while ((index = fullText.indexOf("■ Red", index)) != -1) {
            text.setSpan(new ForegroundColorSpan(colorRed), index, index + 6, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            index += 6;
        }

        index = 0;
        while ((index = fullText.indexOf("■ Green band", index)) != -1) {
            text.setSpan(new ForegroundColorSpan(colorGreen), index, index + 12, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            index += 12;
        }
    }

    private String formatTime(int hour, int minute) {
        return String.format("%02d:%02d", hour, minute);
    }
}
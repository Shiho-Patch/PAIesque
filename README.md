# PAIesque — Training Load & Recovery Analytics

**PAIesque** is an Android application that transforms heart rate data into actionable training insights. It implements scientifically-validated metrics from sports science literature to help athletes and fitness enthusiasts monitor training load, recovery status, and intensity distribution — all while keeping your data entirely on your device.


License: MIT


<div align="center">

|                                                                                                                                            Main Screen                                                                                                                                            |                                                                                                                                          Main Screen                                                                                                                                          |                                                                                                                                               Profile                                                                                                                                               |                                                                                                                                               TRIMP Formula                                                                                                                                               |                                                                                                                                              Polarized Zone                                                                                                                                              |                                                                                                                                      ACWR Settings                                                                                                                                       |                                                                                                                                  Sleep Measurment Time                                                                                                                                  |
|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|
| <a href="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/01.png" target="_blank"><img src="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/01.png" width="150"></a> | <a href="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/02.png" target="_blank"><img src="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/02.png" width="150"></a> | <a href="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/03.png" target="_blank"><img src="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/03.png" width="150"></a> | <a href="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/04.png" target="_blank"><img src="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/04.png" width="150"></a> | <a href="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/05.png" target="_blank"><img src="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/05.png" width="150"></a> | <a href="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/06.png" target="_blank"><img src="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/06.png" width="150"></a> | <a href="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/07.png" target="_blank"><img src="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/07.png" width="150"></a> |
|                                                                                                                                             *TRIMP, ACWR, HRR*                                                                                                                                             |                                                                                                                                          *RHR*                                                                                                                                          |                                                                                                                                              *Global Settings*                                                                                                                                              |                                                                                                                                             *Banister*                                                                                                                                              |                                                                                                                                             *Target Settings*                                                                                                                                             |                                                                                                                                       *EWMA Windows*                                                                                                                                        |                                                                                                                                     *RHR/HRV Time*                                                                                                                                      |

</div>

## Installation

### 1. Recommended - Install and Configure Gadgetbridge

#### a. Install and configure [Gadgetbridge](https://f-droid.org/packages/nodomain.freeyourgadget.gadgetbridge/)

...to read heart rate data from your fitness tracker / wearable, and to write it into Health Connect.

#### b. Enable automatic Export

<div align="center">

|                                                                                                                                           Gadgetbridge                                                                                                                                            |                                                                                                                                           Gadgetbridge                                                                                                                                            |                                                                                                                                           Gadgetbridge                                                                                                                                            |                                                                                                                                           Gadgetbridge                                                                                                                                            |                                                                                                                                           Gadgetbridge                                                                                                                                            |                                                                                                                                             PAIesque                                                                                                                                              |
|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|
| <a href="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/09.png" target="_blank"><img src="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/09.png" width="150"></a> | <a href="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/10.png" target="_blank"><img src="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/10.png" width="150"></a> | <a href="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/11.png" target="_blank"><img src="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/11.png" width="150"></a> | <a href="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/12.png" target="_blank"><img src="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/12.png" width="150"></a> | <a href="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/13.png" target="_blank"><img src="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/13.png" width="150"></a> | <a href="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/14.png" target="_blank"><img src="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/14.png" width="150"></a> |
|                                                                                                                                          *Open Settings*                                                                                                                                          |                                                                                                                                        *Open External Integration*                                                                                                                                         |                                                                                                                                    *Open Health Connect*                                                                                                                                    |                                                                                                                                    *Health Connect*                                                                                                                                     |                                                                                                                                       *Open Select Devices*                                                                                                                                        |                                                                                                                                      *Import into PAIesque*                                                                                                                                       |

</div>

### 2. Install PAIesque

PAIesque is available on [**F-Droid**](https://f-droid.org/packages/org.ojrandom.paiesque/) - the free and open-source app store:

[<img src="https://fdroid.gitlab.io/artwork/badge/get-it-on.png" alt="Get it on F-Droid" height="80">](https://f-droid.org/packages/org.ojrandom.paiesque/)

**Recommended for most users** - automatic updates, verified builds, and easy installation.

## Why Choose This App?

### Transparent, Verifiable Science
Most commercial fitness apps (Garmin, Polar, Whoop) use proprietary algorithms for metrics like Training Effect, Recovery Score, and Body Battery. These calculations are black boxes—users cannot verify how their numbers are derived, and the algorithms can change without notice.

Paiesque takes a different approach. Every metric is implemented from **peer-reviewed, published sports science literature** with formulas you can examine, understand, and verify. When the app shows you a TRIMP score, you know exactly how it was calculated [Banister, 1991; Morton et al., 1990]. When it warns of a high ACWR, you can trace it to the research that established the 0.8-1.3 "sweet spot" [Gabbett, 2016].

### Local-First, No Cloud Lock-In
Commercial fitness ecosystems lock your data into their cloud services. Your heart rate history, training logs, and personal metrics become a liability—you're dependent on their servers, subject to their terms of service, and at risk if they discontinue a product line.

Paiesque stores **everything on your device**. No accounts, no cloud uploads, no data mining. Your training data belongs to you. You can export your complete history as CSV files or full database backups at any time, without asking permission from anyone.

### Only What We Can Verify
Paiesque includes only metrics that can be calculated from **heart rate data alone** using **published, peer-reviewed methods**. This means no proprietary "Training Effect" scores, no undisclosed "Recovery" algorithms, no "Body Battery" with secret formulas. If the science isn't published, it's not in this app.

For a detailed discussion of why certain popular metrics (like aerobic/anaerobic contribution scores) are not included—and the laboratory conditions required to calculate them properly—see the in-app Help.

---

## Features

### Training Load (TRIMP)

- **Banister TRIMP** — Original exponential weighting model with sex-specific coefficients [Banister, 1991; Morton et al., 1990]
- **iTRIMP** — Individualized TRIMP with fitness-based b coefficient [Stagno et al., 2007]
- **LT-TRIMP (Cheng)** — Lactate threshold-based TRIMP with linear/exponential breakpoint [Cheng et al., 1992]
- **PAI-like** — Scaled TRIMP to 0-100 scale, inspired by Personal Activity Intelligence research [Nes et al., 2017]

### Load Monitoring (EWMA & ACWR)

- **EWMA (Exponentially Weighted Moving Average)** — More sensitive than simple rolling averages [Murray et al., 2017]
- **ACWR (Acute:Chronic Workload Ratio)** — Injury risk monitoring with configurable windows (default 7:28 days) [Gabbett, 2016]
- **Coupled/Uncoupled calculation** — Addresses mathematical coupling concerns [Lolli et al., 2019]

### Recovery Metrics (RHR & HRV)

- **Resting Heart Rate** — Adaptive percentile (5th-15th) during user-defined sleep window [Task Force, 1996]
- **Heart Rate Variability** — RMSSD averages during sleep [Task Force, 1996]
- **Trend lines** — 7-day acute and 30-day chronic EWMA with warning thresholds (+5 bpm for RHR, -10% for HRV) [Meeusen et al., 2013; Plews et al., 2013]

### Polarized Training

- **Polarized Score** — 0-100 measure of alignment with your zone targets (only penalizes under-target) [Seiler & Tønnessen, 2009]
- **Zone Achievements** — Daily and rolling 7-day percentages of time in low/moderate/high zones

### Interactive Chart

- Zoomable SVG chart with layered metrics
- Toggle layers: TRIMP, 7-day Load, ACWR/Polarized, RHR Daily/Trends, HRV Daily/Trends
- Configurable date range with logarithmic and rate-dependent sliders

### Data Management

- **Health Connect integration** — Reads HR and HRV data from any device that writes to Health Connect
- **CSV Export** — Export all tables with detailed column explanations for analysis in R/Python/Excel
- **CSV Import** — Import devices, heart rate samples, and HRV samples
- **Full Backup** — Complete database snapshot (.db) for migration or archiving
- **Delete All Data** — Complete local data removal

### Educational Resources

- **Dynamic Legend** — Tap any metric for detailed explanations, research citations, and direct links to relevant settings
- **Comprehensive Help** — Built-in HTML help covering all metrics, formulas, and references

### Privacy First

- **No accounts** — Everything stays on your device
- **No analytics** — Zero tracking, zero ads
- **No cloud** — All data stored locally in SQLite
- **Full data ownership** — Export your data anytime, delete everything with one action

---

## Getting Started

### Using Gadgetbridge with Paiesque
Gadgetbridge is an open-source app that communicates directly with wearables (smartwatches, fitness trackers, chest straps) without sending any data to the manufacturer's cloud. It pairs with Paiesque in two ways:

1. **Direct integration** — Gadgetbridge writes heart rate data to Health Connect, which Paiesque reads
2. **No data leaks** — Unlike manufacturer apps (Garmin Connect, Polar Flow, etc.), Gadgetbridge doesn't upload your health data to external servers

This combination gives you complete control: open-source firmware communication (Gadgetbridge) plus open-source analytics (Paiesque), with no commercial cloud services between.

### Prerequisites
- Android device with **Health Connect** installed (available on Google Play)
- Heart rate data synced to Health Connect from Gadgetbridge or another source

### First Run
1. **Grant Health Connect permissions** — The app requests READ_HEART_RATE and READ_HEART_RATE_VARIABILITY permissions
2. **Sync data** — Choose to sync immediately or import from a backup
3. **Configure your profile** — Set age, gender, fitness level, and preferred HR calculation methods
4. **Start analyzing** — Explore the chart, toggle layers, and adjust date ranges

### Data Sources
Paiesque reads from **Health Connect**, which aggregates data from:
- Gadgetbridge (recommended for open-source wearables)
- Smartwatches (Garmin, Samsung, Apple Watch via third-party sync)
- Chest straps (Polar, Wahoo, etc.)
- Any app that writes to Health Connect

---

## Why Some Metrics Are Not Included

Commercial fitness apps often display metrics like "Aerobic/Anaerobic Training Effect," "EPOC" (Excess Post-Exercise Oxygen Consumption), or detailed breakdowns of alactic vs. lactic energy system contributions. Paiesque does not calculate these metrics for specific, evidence-based reasons:

### Aerobic/Anaerobic Contribution Scores
Metrics like the 0-5 Training Effect in commercial systems (Firstbeat, 2024) are proprietary algorithms. While these metrics are used by over 1,000 elite teams worldwide [Firstbeat Analytics, 2023], the exact calculations are not publicly documented for independent verification [Firstbeat Technologies, 2023]. The white papers describing them are not peer-reviewed publications with transparent methodologies.

The only peer-reviewed method with strong evidence for quantifying anaerobic contribution—MAOD (Maximal Accumulated Oxygen Deficit)—requires laboratory conditions [Medbø et al., 1988; Ambaum & Hoppe, 2025]:
- Multiple submaximal tests on a treadmill or cycle ergometer to establish oxygen demand
- A supramaximal test to exhaustion requiring maximal effort under supervision
- Metabolic cart for breath-by-breath oxygen measurement

These conditions cannot be replicated from heart rate data alone.

### EPOC (Excess Post-Exercise Oxygen Consumption)
EPOC prediction models in commercial wearables require:
- Classification of exercise type (continuous vs. interval vs. accumulated) [Jung et al., 2021]
- Knowledge of body composition (fat-free mass) [Jung et al., 2021]
- Controlled conditions rather than real-world 24/7 monitoring

These parameters are not available from heart rate data alone.

### Alactic vs. Lactic Contribution
Methods that distinguish between alactic and lactic energy contributions (PCr-La-O₂ models) require either:
- Muscle biopsy samples to measure phosphocreatine depletion [Bangsbo, 1998]
- Post-exercise oxygen consumption measurement with specific protocols

Neither is feasible from consumer-grade heart rate monitors.

**Our philosophy**: If you find published, peer-reviewed research with transparent methods that can be calculated from heart rate data alone, those metrics are candidates for future integration. The app only includes metrics we can verify and reproduce from first principles. See the in-app Help for a more detailed discussion.

---

## Scientific References

**TRIMP Methods**

- Banister, E. W. (1991). Modeling elite athletic performance. In: Physiological Testing of the High-Performance Athlete, pp. 403-424.
- Morton, R. H., Fitz-Clarke, J. R., & Banister, E. W. (1990). Modeling human performance in running. Journal of Applied Physiology, 69(3), 1171-1177.
- Stagno, K. M., Thatcher, R., & van Someren, K. A. (2007). A modified TRIMP to quantify the in-season training load of elite soccer players. Journal of Sports Sciences, 25(6), 629-634.
- Cheng, B., Kuipers, H., Snyder, A. C., Keizer, H. A., Jeukendrup, A., & Hesselink, M. (1992). A new approach for the determination of the individual anaerobic threshold. International Journal of Sports Medicine, 13(5), 354-361.
- Nes, B. M., Gutvik, C. R., Lavie, C. J., Nauman, J., & Wisløff, U. (2017). Personalized Activity Intelligence (PAI) for Prevention of Cardiovascular Disease and Promotion of Physical Activity. The American Journal of Medicine, 130(3), 328–336.

**EWMA & ACWR**

- Murray, N. B., Gabbett, T. J., Townshend, A. D., & Blanch, P. (2017). Calculating acute:chronic workload ratios using exponentially weighted moving averages provides a more sensitive indicator of injury likelihood than rolling averages. British Journal of Sports Medicine, 51(9), 749-754.
- Gabbett, T. J. (2016). The training—injury prevention paradox: should athletes be training smarter and harder? British Journal of Sports Medicine, 50(5), 273-280.
- Griffin, A., Kenny, I. C., Comyns, T. M., & Lyons, M. (2021). The association between the acute:chronic workload ratio and injury and its application in team sports: A systematic review. British Journal of Sports Medicine, 55(3), 145-152.
- Lolli, L., Batterham, A. M., Hawkins, R., Kelly, D. M., Strudwick, A. J., Thorpe, R. T., & Gregson, W. (2019). Mathematical coupling in the acute:chronic workload ratio. British Journal of Sports Medicine, 53(20), 1313-1314.

**Recovery Metrics (RHR & HRV)**

- Task Force of the European Society of Cardiology and the North American Society of Pacing and Electrophysiology. (1996). Heart rate variability: standards of measurement, physiological interpretation, and clinical use. European Heart Journal, 17(3), 354-381.
- Plews, D. J., Laursen, P. B., Stanley, J., Kilding, A. E., & Buchheit, M. (2013). Heart rate variability in athletes: a meta-analysis. Sports Medicine, 43(5), 379-394.
- Meeusen, R., Duclos, M., Foster, C., Fry, A., Gleeson, M., Nieman, D., ... & Urhausen, A. (2013). Prevention, diagnosis, and treatment of the overtraining syndrome: joint consensus statement of the European College of Sport Science and the American College of Sports Medicine. European Journal of Sport Science, 13(1), 1-24.
- Buchheit, M. (2014). Monitoring training status with HRV. International Journal of Sports Physiology and Performance, 9(5), 744-754.
- Stanley, J., Peake, J. M., & Buchheit, M. (2013). Cardiac parasympathetic reactivation following exercise: implications for training prescription. Sports Medicine, 43(12), 1259-1277.

**Polarized Training**

- Seiler, S., & Tønnessen, E. (2009). Intervals, thresholds, and long slow distance: the role of intensity and duration in endurance training. International Journal of Sports Physiology and Performance, 4(3), 387-391.
- Stöggl, T., & Sperlich, B. (2014). Polarized training has greater effects on performance than threshold, high intensity, or high volume training. Frontiers in Physiology, 5, 33.
- Muñoz, I., Seiler, S., Bautista, J., España, J., Larumbe, E., & Esteve-Lanao, J. (2014). Does polarized training improve performance in recreational runners? International Journal of Sports Physiology and Performance, 9(2), 265-272.

**Excluded Metrics References**

- Ambaum, C., & Hoppe, M. W. (2025). Evaluation of methods to quantify aerobic-anaerobic energy contributions during sports and exercise — a systematic review and best-evidence synthesis. Frontiers in Sports and Active Living, 7, 1650741.
- Bangsbo, J. (1998). Quantification of anaerobic energy production during intense exercise. Medicine & Science in Sports & Exercise, 30(1), 47-52.
- Firstbeat Analytics. (2023). Global adoption statistics. Firstbeat Sports Report.
- Firstbeat Technologies. (2023). Firstbeat Training Effect algorithm description. Firstbeat White Paper.
- Jung, W. S., Hwang, H., Kim, J., Park, H. Y., & Lim, K. (2021). Development of regression models for predicting excess post-exercise oxygen consumption after different modes of exercise. European Journal of Applied Physiology, 121(10), 2857-2867.
- Medbø, J. I., Mohn, A. C., Tabata, I., Bahr, R., Vaage, O., & Sejersted, O. M. (1988). Anaerobic capacity determined by maximal accumulated O2 deficit. Journal of Applied Physiology, 64(1), 50-60.

---

## Export Data Structure

CSV exports include all tables with detailed column explanations:

| Table | Description |
|-------|-------------|
| devices.csv | Device metadata (manufacturer, model, identifier) |
| heart_rate_samples.csv | Raw heart rate measurements |
| hrv_samples.csv | Raw HRV measurements (RMSSD) |
| daily_training_metrics.csv | Daily TRIMP scores, zone distribution, EWMA, ACWR, polarized scores |
| daily_rhr.csv | Daily resting heart rates with EWMA trends |
| daily_hrv.csv | Daily HRV averages with EWMA trends |
| calculation_tracker.csv | Last processed dates for incremental calculations |
| app_preferences.csv | All user settings by category |

See the in-app Help for full column explanations.

---

## Settings & Customization

### Global Profile
- Age, gender, fitness level (0-100)
- Resting Heart Rate (manual or app-calculated)
- Maximum Heart Rate (manual or formula-based: Tanaka, Shargal, HUNT, Fox)

### Method-Specific
- **Banister TRIMP**: Sex-specific coefficients, optional b coefficient adjustment
- **iTRIMP**: Individualized b coefficient (1.5-4.0)
- **LT-TRIMP**: Fitness-based lactate threshold estimation
- **PAI**: Base method selection (Banister/iTRIMP/LT-TRIMP) and calibration factor

### Load Monitoring
- Acute window (3-9 days) and chronic window (14-35 days) for EWMA
- Coupled/uncoupled ACWR calculation

### Recovery Metrics
- Sleep window configuration (start/end time)
- Acute/chronic windows for RHR/HRV trends
- Data source selection (same as training device or all devices combined)

### Polarized Training
- Adjustable zone targets (default: 70% low, 10% moderate, 20% high)

---

## Implementation Insights

### From Heart Rate to TRIMP Score

```mermaid
flowchart TD
    subgraph TRIMP_Formulas["TRIMP CALCULATION METHODS"]
        direction TB
        
        subgraph Common["Common Parameters"]
            HRrest["HRrest - Resting Heart Rate"]
            HRmax["HRmax - Maximum Heart Rate"]
            HR["HR - Current Heart Rate"]
            HRr["HRratio = (HR - HRrest) / (HRmax - HRrest)"]
            duration["duration - seconds in interval"]
        end
        
        subgraph Banister["BANISTER TRIMP (1991)"]
            BAN_title["TRIMP = duration × HRr × a × e^(b × HRr)"]
            BAN_a["a coefficient:<br/>Male: 0.64 | Female: 0.86"]
            BAN_b["b coefficient:<br/>Male: 1.92 | Female: 1.67"]
            BAN_note["Continuous exponential curve<br/>No breakpoint<br/>Validated in endurance sports"]
        end
        
        subgraph iTRIMP["iTRIMP (Stagno et al., 2007)"]
            ITR_title["iTRIMP = duration × HRr × e^(b × HRr)"]
            ITR_b["b coefficient: 1.5 - 4.0<br/>Individualized from lactate profile"]
            ITR_note["Fitness-based default in app:<br/>b = 1.5 + (fitness/100) × 2.5<br/>Validated in team sports"]
        end
        
        subgraph LT_TRIMP["LT-TRIMP (Cheng-based)"]
            LT_title1["For HR ≤ LT:"]
            LT_form1["TRIMP = 0.5 × (HR - HRrest) / (LT - HRrest)"]
            
            LT_title2["For HR > LT:"]
            LT_form2["TRIMP = 0.5 + sexFactor × ((HR - LT)/(HRmax - LT)) × e^(b × ((HR - LT)/(HRmax - LT)))"]
            
            LT_sex["sexFactor: Male 0.64 | Female 0.86"]
            LT_b["b: Male 1.92 | Female 1.67"]
            LT_LT["LT - Lactate Threshold HR<br/>Estimated from fitness level:<br/>Untrained: 65% HRmax<br/>Recreational: 75%<br/>Trained: 82%<br/>Elite: 88%"]
            LT_note["Linear below LT, exponential above LT<br/>Smooth transition at 0.5"]
        end
        
        subgraph PAI["PAI (Personal Activity Intelligence)"]
            PAI_title["PAI = baseTRIMP × calibration × 100"]
            PAI_base["Base method: Banister, iTRIMP, or LT-TRIMP"]
            PAI_cal["Calibration factors:<br/>LT-TRIMP: 3.2<br/>Banister: 1.0<br/>iTRIMP: 0.48"]
            PAI_note["7-day rolling (EWMA)<br/>100 PAI/week = evidence-based health target"]
        end
        
        subgraph Thresholds["Scoring Thresholds (where accumulation begins)"]
            TH_rest["Resting HR: Most sensitive, counts all activity"]
            TH_50max["50% HRmax: Moderate filtering (Edwards, 1993)"]
            TH_50hrr["50% HRR: Personalized (Karvonen, 1957)"]
        end
        
        Common --> Banister
        Common --> iTRIMP
        Common --> LT_TRIMP
        Common --> PAI
    end
```

### Implementing Core Classes

[TrimpCalculator.java](https://framagit.org/ojrandom/paiesque/-/blob/main/app/src/main/java/org/ojrandom/paiesque/calculation/trimp/TrimpCalculator.java?ref_type=heads)  
[TrainingMetricsCalculator.java](https://framagit.org/ojrandom/paiesque/-/blob/main/app/src/main/java/org/ojrandom/paiesque/calculation/trimp/TrainingMetricsCalculator.java?ref_type=heads)  
[SimpleRHRCalculator.java](https://framagit.org/ojrandom/paiesque/-/blob/main/app/src/main/java/org/ojrandom/paiesque/calculation/recovery/SimpleRHRCalculator.java?ref_type=heads)  
[SimpleHrvCalculator.java](https://framagit.org/ojrandom/paiesque/-/blob/main/app/src/main/java/org/ojrandom/paiesque/calculation/recovery/SimpleHrvCalculator.java?ref_type=heads)

## Similar Products

- [Mia Health by NTNU](https://miahealth.no/en/about-mia) (Note: Uses a newer AQ algorithm)
- [Strava's fitness score](https://support.strava.com/hc/en-us/articles/360032451811-Fitness)
- [Garmin's Intensity Minutes](https://www.garmin.com/en-US/garmin-technology/health-science/intensity-minutes/)

[Comparison of Fitness Scoring Systems and Methods](https://framagit.org/ojrandom/paiesque/-/wikis/Comparison-of-Fitness-Scoring-Systems-and-Methods)

## For Developers: Setup & Building

### Prerequisites

- Android Studio (latest version recommended)
- JDK 11 or higher
- Android SDK Platform 33 or higher
- Git

### Build from Source

#### Clone the repository

    git clone https://codeberg.org/ojrandom/paiesque
    cd paiesque

#### Open in Android Studio

    android-studio .

#### Or build from command line

    ./gradlew assembleDebug

## License

MIT License

Copyright (c) 2025 Paiesque Contributors

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.


## Contributing

Contributions are welcome! Please feel free to submit pull requests or open issues for:

- Code contributions
- Bug fixes
- Validation of formulas and scientific sources
- ...

---

Paiesque — Because your training data should be yours.

This text is outdated, see [here](https://codeberg.org/ojrandom/paiesque/issues/18) for more.

---

# PAIesque: A Privacy-Focused Comprehensive Fitness Tracking Application

<div align="center">

|                                                                                                                                            Main Screen                                                                                                                                            |                                                                                                                                          Main Screen                                                                                                                                          |                                                                                                                                               Profile                                                                                                                                               |                                                                                                                                               TRIMP Formula                                                                                                                                               |                                                                                                                                              Polarized Zone                                                                                                                                              |                                                                                                                                      ACWR Settings                                                                                                                                       |                                                                                                                                           Measurment Time Date Range                                                                                                                                            |
|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|
| <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/01.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/01.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/02.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/02.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/03.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/03.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/04.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/04.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/05.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/05.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/06.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/06.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/07.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/07.png" width="150"></a> |
|                                                                                                                                             *TRIMP, ACWR, HRR*                                                                                                                                             |                                                                                                                                          *RHR*                                                                                                                                          |                                                                                                                                              *Global Settings*                                                                                                                                              |                                                                                                                                             *Banister*                                                                                                                                              |                                                                                                                                             *Target Settings*                                                                                                                                             |                                                                                                                                       *EWMA Windows*                                                                                                                                        |                                                                                                                                       *RHR/HRV Time*                                                                                                                                       |

</div>[format.html](../../dev/format.html)

## Installation

### 1. Prerequisite - Gadgetbridge

#### a. Install and configure [Gadgetbridge](https://f-droid.org/packages/nodomain.freeyourgadget.gadgetbridge/)

...to read heart rate data from your fitness tracker / wearable, and to write it into Health Connect.

#### b. Enable automatic Export

<div align="center">

|                                                                                                                                           Gadgetbridge                                                                                                                                            |                                                                                                                                           Gadgetbridge                                                                                                                                            |                                                                                                                                           Gadgetbridge                                                                                                                                            |                                                                                                                                           Gadgetbridge                                                                                                                                            |                                                                                                                                           Gadgetbridge                                                                                                                                            |                                                                                                                                             PAIesque                                                                                                                                              |
|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|
| <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/09.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/09.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/10.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/10.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/11.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/11.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/12.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/12.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/13.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/13.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/14.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/14.png" width="150"></a> |
|                                                                                                                                          *Open Settings*                                                                                                                                          |                                                                                                                                        *Open External Integration*                                                                                                                                         |                                                                                                                                    *Open Health Connect*                                                                                                                                    |                                                                                                                                    *Health Connect*                                                                                                                                     |                                                                                                                                       *Open Select Devices*                                                                                                                                        |                                                                                                                                      *Import into PAIesque*                                                                                                                                       |

</div>

### 2. For Users: Install the App

Cardiovascular Fitness Tracker is available on [**F-Droid**](https://f-droid.org/packages/org.ojrandom.paiesque/) - the free and open-source app store:

[<img src="https://fdroid.gitlab.io/artwork/badge/get-it-on.png" alt="Get it on F-Droid" height="80">](https://f-droid.org/packages/org.ojrandom.paiesque/)

**Recommended for most users** - automatic updates, verified builds, and easy installation.

As an alternative to F-Droid, you could use apps like [Obtainium](https://f-droid.org/de/packages/dev.imranr.obtainium.fdroid/).

### 3. For Developers: Build from Source

If you want to contribute, test development versions, or customize the app:

```
git clone https://codeberg.org/ojrandom/paiesque
cd paiesque
./gradlew assembleDebug
```


## Application Overview
PAIesque is a privacy-focused Android application for fitness tracking and recovery monitoring. It implements multiple scientific models (TRIMP, iTRIMP, PAI) to quantify training load and tracks recovery metrics (RHR, HRV) using local data from Health Connect. All calculations are performed on-device, no personal data is uploaded, and formulas are fully documented with scientific references. The app successfully translates complex sports science concepts into a usable mobile application and could serve as a model example of a data-driven, privacy-respecting fitness tool.

**1. Core Features & Functionality**

**Training Load Analysis:**
- **Banister TRIMP:** Exponential model with sex-specific coefficients
- **iTRIMP:** Individualized version using fitness-based parameters
- **LT-TRIMP (Cheng):** Custom implementation using Lactate Threshold as breakpoint
- **PAI:** Health-outcome-focused metric scaled to 100-point weekly target

**Recovery Monitoring:**
- **Resting Heart Rate (RHR):** Percentile-based calculation during user-defined sleep window
- **Heart Rate Variability (HRV):** Average RMSSD during sleep window
- **Trend analysis** using Exponentially Weighted Moving Averages (EWMA) with configurable windows

**Training Metrics Provided:**
- **Daily TRIMP scores** with breakdown by intensity zone (low/moderate/high)
- **Time in zone** (minutes per day in each intensity zone)
- **Acute:Chronic Workload Ratio (ACWR)** for injury risk monitoring
- **Polarized training score** (0-100) measuring alignment with target intensity distribution
- **Rolling 7-day loads** (EWMA-based for non-PAI methods, simple sum for PAI)
- **Zone achievement percentages** showing how well training targets are met

**Visualization:**
- Dual stacked bar chart (SVG-based) showing training load and time-in-zone by intensity
- Overlay layers for RHR/HRV trends, ACWR, and polarized training metrics
- Interactive date range selection and zoom controls

**Data Management:**
- **Health Connect integration:** Reads heart rate and HRV data from wearables (local only, no cloud upload)
- **Backup/Restore:** Full database backup functionality
- **CSV Import/Export:** Manual data entry and portability

**Settings:**
- Each method has dedicated settings with expandable educational sections
- Includes scientific explanations, references, and live parameter visualization charts
- Full transparency: all formulas and calculations are documented within the app


> **Disclaimer**: This is an independent implementation based on published research principles. It is not affiliated with or endorsed by NTNU CERG. For official PAI scores, use authorized applications. *PAI® is a registered trademark.*

## Why Choose This App?

### Universal Standard Across Devices

- **Device Independence**: Get [consistent scores](https://codeberg.org/ojrandom/paiesque/wiki/Why-a-Consistent-Standard-Matters) regardless of your fitness tracker model.
- **Manufacturer-Agnostic**: Works with any device supported by Gadgetbridge (Amazfit, Fitbit, Huawei, Xiaomi, and many more).
- **Data Consistency**: Same calculation method applied to all your historical data.

See this [dedicated page](https://codeberg.org/ojrandom/paiesque/wiki/Why-a-Consistent-Standard-Matters) for a practical demonstration of the problem.

### Open & Transparent

- **Open Source**: Full visibility into the algorithms and calculations.
- **No Black Box**: Understand exactly how your scores are calculated.
- **Community-Driven**: Developed openly with community input and review.

### Privacy-First

- **Local Processing**: All calculations happen on your device—no cloud dependency.
- **Your Data Stays Yours**: Heart rate data never leaves your phone.
- **Offline Capable**: Works completely without an internet connection.

## Tested Devices & Wearables

This app works with any device supported by Gadgetbridge.

### Bonus Privacy

Devices that allow you to disable Bluetooth to prevent tracking:
- Amazfit Active 2 (Round)

Use [BLE Radar](https://f-droid.org/packages/f.cking.software/) to check what data your devices broadcast.

#### Core Algorithm of Fitness Score

```mermaid
flowchart TD
    subgraph Input["Data Sources"]
        HC[Health Connect<br/>Heart Rate & HRV]
        CSV[CSV Import]
        BACKUP[Backup Restore]
    end

    subgraph Processing["Core Processing Layer"]
        direction TB
        DB[(SQLite Database)]
        
        subgraph Calculations["Calculation Engine"]
            TC[TrimpCalculator]
            RC[RHR Calculator]
            HCALC[HRV Calculator]
            TMC[Training Metrics Calculator]
        end
    end

    subgraph TRIMP["TRIMP Score Generation"]
        direction TB
        HR[Heart Rate Data]
        
        subgraph Formulas["TRIMP Formulas"]
            BAN[Banister TRIMP<br/>duration × HRr × a × e^(b × HRr)]
            ITR[iTRIMP<br/>duration × HRr × e^(b × HRr)]
            LT[LT-TRIMP<br/>Linear below LT<br/>Exponential above LT]
            PAI[PAI<br/>baseTRIMP × calibration × 100]
        end
        
        subgraph Zones["Intensity Zones"]
            Z1[Zone 1: Low<br/>< 85% LT]
            Z2[Zone 2: Moderate<br/>85-105% LT]
            Z3[Zone 3: High<br/>> 105% LT]
        end
        
        HR --> Formulas
        Formulas --> Z1
        Formulas --> Z2
        Formulas --> Z3
        Z1 --> DAILY[Daily Results:<br/>• Total TRIMP<br/>• Score per zone<br/>• Time per zone]
        Z2 --> DAILY
        Z3 --> DAILY
    end

    subgraph Recovery["Recovery Metrics"]
        direction TB
        SLEEP[Sleep Window<br/>User-defined hours]
        
        subgraph RHRCalc["RHR Calculation"]
            RHR_WIN[Filter readings<br/>in sleep window]
            RHR_PCT[Adaptive percentile<br/>300+ → 5th<br/>150+ → 8th<br/>75+ → 10th<br/><75 → 15th]
            RHR_VAL[Daily RHR value]
        end
        
        subgraph HRVCalc["HRV Calculation"]
            HRV_WIN[Filter readings<br/>in sleep window]
            HRV_AVG[Average RMSSD]
            HRV_VAL[Daily HRV average]
        end
        
        SLEEP --> RHR_WIN
        SLEEP --> HRV_WIN
        RHR_WIN --> RHR_PCT --> RHR_VAL
        HRV_WIN --> HRV_AVG --> HRV_VAL
    end

    subgraph Advanced["Advanced Training Metrics"]
        direction TB
        
        subgraph EWMA["EWMA Calculation"]
            LAMBDA[λ = 2/(window+1)]
            EWMA7[7-day EWMA<br/>= value×λ + prev×(1-λ)]
            EWMA30[30-day EWMA<br/>= value×λ + prev×(1-λ)]
        end
        
        subgraph ACWR["ACWR Calculation"]
            ACWR_VAL[ACWR = acuteEWMA / chronicEWMA]
            ZONES[Risk Zones:<br/>• <0.8: Under-training<br/>• 0.8-1.3: Sweet spot<br/>• >1.3: Injury risk]
        end
        
        subgraph POL["Polarized Score"]
            TARGET[Target distribution:<br/>Low 70% / Mod 10% / High 20%]
            DEVIATION[Only penalize below target]
            SCORE[Score = 100 - total deviation]
        end
        
        subgraph ACH["Zone Achievement"]
            ACH_DAILY[Daily: % of target achieved]
            ACH_ROLLING[7-day rolling average<br/>of achievement %]
        end
        
        EWMA --> ACWR_VAL
        ACWR_VAL --> ZONES
        TARGET --> DEVIATION --> SCORE
        ACH_DAILY --> ACH_ROLLING
    end

    subgraph Rolling["Rolling Loads"]
        direction TB
        ROLL_SCORE[Rolling Score EWMA<br/>• Low zone EWMA<br/>• Moderate zone EWMA<br/>• High zone EWMA]
        ROLL_TIME[Rolling Time Sums<br/>• 7-day sum by zone<br/>• Hours per zone]
    end

    subgraph Output["Output & Visualization"]
        MAIN[Main Chart]
        
        subgraph Layers["Chart Layers"]
            L1[Layer 1: TRIMP bars<br/>Top: scores | Bottom: minutes]
            L2[Layer 2: 7-day rolling<br/>Top: EWMA | Bottom: time sums]
            L3[Layer 3: ACWR/Polarized<br/>ACWR line | Zone lines | Scores]
            L4[Layer 4: RHR<br/>Daily points | EWMA trends]
            L5[Layer 5: HRV<br/>Daily squares | EWMA trends]
        end
        
        LEGEND[Educational Legend<br/>with scientific references]
        
        MAIN --> Layers
        MAIN --> LEGEND
    end

    Input --> DB
    DB --> Calculations
    Calculations --> TC
    Calculations --> RC
    Calculations --> HCALC
    TC --> TRIMP
    RC --> Recovery
    HCALC --> Recovery
    TRIMP --> DB
    Recovery --> DB
    DB --> TMC
    TMC --> Advanced
    TMC --> Rolling
    Advanced --> DB
    Rolling --> DB
    DB --> Output
```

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

TODO

## Similar Products

- [Mia Health by NTNU](https://miahealth.no/en/about-mia) (Note: Uses a newer AQ algorithm)
- [Strava's fitness score](https://support.strava.com/hc/en-us/articles/360032451811-Fitness)
- [Garmin's Intensity Minutes](https://www.garmin.com/en-US/garmin-technology/health-science/intensity-minutes/)

## Comparison of Fitness Scoring Systems and Methods

### 1. Comparison of Specific Fitness Scoring Systems

The following table details specific systems, including the open-source PAIesque app, comparing their formulas, heart rate methods, and practical aspects like transparency and cost.

| Feature / System | Heart Rate Zone & Point Calculation | Heart Rate Zone Basis | Primary Purpose | Accessibility, Transparency & Limitations |
| :--- | :--- | :--- | :--- | :--- |
| **Personal Activity Intelligence (PAI)** | **Formula not public.** Algorithm derived from the HUNT Fitness Study (n=4,631) and validated in the general HUNT population (n=39,298) over a mean follow-up of 26.2 years [Nes et al., 2013]. Points based on heart rate above a personalized threshold over a **7-day period**. Higher intensity yields points faster. | Uses a **personalized model** based on age, sex, resting HR, and max HR. Research confirms association with reduced cardiovascular disease mortality risk [Nes et al., 2013]. | **Long-term health outcome.** Achieving **≥100 PAI weekly** associated with reduced risk of cardiovascular disease mortality [Nes et al., 2013; Kieffer et al., 2021]. | **Proprietary/Black Box.** Official metric commercialized by Mio Global. Requires compatible devices or app. |
| **PAIesque App** | **Formulas fully disclosed.** Four selectable TRIMP methods:<br/>• **Banister TRIMP:** `duration × HRr × a × e^(b × HRr)` [Banister, 1991; Morton et al., 1990]<br/>• **iTRIMP:** `duration × HRr × e^(b × HRr)` [Stagno et al., 2007]<br/>• **LT-TRIMP:** Linear below LT, exponential above (Cheng-based)<br/>• **PAI:** `baseTRIMP × calibration × 100`<br/><br/>All use **exponential weighting** where higher intensity yields exponentially more points. 7-day **EWMA** [Murray et al., 2017]. | Based on **Heart Rate Reserve (HRR)**: `HRr = (HR - RHR) / (maxHR - RHR)`. Zones defined relative to **Lactate Threshold** (85% LT = low/moderate, 105% LT = moderate/high) [Seiler & Tønnessen, 2009]. LT estimated from fitness level [Mader et al., 1976]. | **Research-based training & recovery monitoring.** Provides transparent TRIMP, RHR, HRV, ACWR, and polarized metrics. | **Open Source & Transparent.** All calculations visible. **Free, no subscription.** Works with **Health Connect** (any device). Full privacy: all data stays on device. |
| **Fitbit Active Zone Minutes** | Points accrue for time in 3 zones:<br/>• **Fat Burn** (> 40% HRR): 1x point/min.<br/>• **Cardio** (> 70% HRR): 2x points/min.<br/>• **Peak** (> 85% HRR): 2x points/min. Goal: **≥150 AZM/week** aligned with WHO/AHA recommendations [Garber et al., 2011]. | Uses **Heart Rate Reserve (HRR)** for personalized zones based on resting heart rate and age [Karvonen et al., 1957]. | **Meeting weekly activity guidelines.** Provides real-time on-wrist feedback when entering zones. | **Proprietary but clear.** Zone logic is published. Requires **Fitbit device & app** (subscription for premium features). |
| **Garmin Intensity Minutes** | Points for time in 2 levels:<br/>• **Moderate** (≥ 50% HRR / 64% Max HR): 1x minute.<br/>• **Vigorous** (≥ 70% HRR / 77% Max HR): 2x minutes. Goal: 150+ min/week [Garber et al., 2011]. | **User-configurable basis:** <br/>1. **% of HRR** (Karvonen method) [Karvonen et al., 1957].<br/>2. % of Max HR.<br/>3. **% of Lactate Threshold** (most accurate for performance) [Faude et al., 2009]. | **Guideline-based activity tracking & training.** Integrates with broader Garmin ecosystem including VO2max, HRV status, and performance condition. | **Proprietary but flexible.** User can choose and customize calculation basis. Estimates provided by **Firstbeat Analytics**. Requires **Garmin device**. |
| **Strava Relative Effort** | **Formula partially known but exact algorithm proprietary.** Relative Effort depends on time spent in each heart rate zone. Based on TRIMP (Training Impulse) concept where `Relative Effort = (Normalized Heart Rate as % of HRR)² × Duration` [Banister, 1991]. Vigorous efforts exponentially weighted. | Relies on **Heart Rate Reserve (HRR)** to normalize effort [Karvonen et al., 1957]. Requires accurate user profiles for Max HR and Resting HR. | **Athletic training load management.** Quantifies workout strain to balance training and prevent overtraining. Fitness/Freshness curves derived from relative effort values. | **Proprietary formula.** Exact algorithm is a trade secret. Requires a **heart rate monitor** and **Strava subscription** for full analysis. |

### 2. Foundational Exercise Intensity Methods

These are the general, science-based methods used in medical studies and by professionals to prescribe and analyze exercise. The systems above are often built upon these principles.

| Method | Core Principle & Formula | Heart Rate Basis | Primary Application | Relation to Scoring Systems |
| :--- | :--- | :--- | :--- | :--- |
| **Karvonen Method (HRR)** | **Calculates Target HR Zone**: `Target HR = [(Max HR - Resting HR) × %Intensity] + Resting HR`. Personalizes intensity based on individual reserve capacity. Equivalent to a desired percentage of VO2max [Swain et al., 1994]. | **Heart Rate Reserve (HRR)**: `HRR = Max HR - Resting HR` [Karvonen et al., 1957]. This is the **standard medical/physiological definition** [ACSM, 2021]. | **Clinical exercise prescription, personalized training zones.** Target range typically 50-85% of VO2max [Garber et al., 2011]. | **Foundation for PAIesque, Fitbit, and Garmin's HRR mode.** PAI's model is almost certainly based on HRR principles. |
| **Percent of Max Heart Rate** | **Simpler Target HR**: `Target HR = Max HR × %Intensity`. Uses a fixed percentage of theoretical maximum. | **Maximum Heart Rate (HRmax)**: Often estimated by formulas like `220 - age` (less accurate) [Tanaka et al., 2001]. | **General fitness guidance, population-level recommendations.** | **Garmin offers this as a simpler option.** Less personalized than HRR [Garmin, 2023]. |
| **Training Impulse (TRIMP)** | **Quantifies Training Load**: Original `TRIMP = Duration (min) × ΔHR Ratio × Gender Factor`. `ΔHR Ratio = (Exercise HR - Resting HR) / (Max HR - Resting HR)` [Banister, 1991]. | Based on **Heart Rate Reserve (HRR)** for the ΔHR Ratio component [Karvonen et al., 1957]. A foundational model for internal load [Borresen & Lambert, 2009]. | **Sports science research, periodization for athletes.** | **Historical Context:** Strava's Relative Effort and PAI's algorithm are sophisticated evolutions of this HRR-based load concept [Strava, 2023]. PAIesque implements four TRIMP variants directly. |
| **EWMA ACWR** | **Acute:Chronic Workload Ratio**: `ACWR = acuteEWMA / chronicEWMA` where EWMA = `value × λ + previous × (1-λ)`, λ = `2/(window+1)`. Research shows EWMA model more sensitive for detecting increases in injury risk than rolling averages [Murray et al., 2017]. | Based on daily workload values (e.g., TRIMP scores). Windows studied: acute (typically 7d), chronic (typically 28d) [Griffin et al., 2021]. | **Injury risk monitoring.** Very high ACWR (>2.0) associated with increased injury risk (RR=6.52-21.28 for total distance) [Carey et al., 2018]. | **PAIesque implements EWMA ACWR** based on this research, with configurable windows and coupled/uncoupled modes [Lolli et al., 2019]. |
| **Polarized Training** | **Intensity distribution**: Elite endurance athletes show training patterns with ~80% low intensity, ~20% high intensity, minimal moderate intensity [Seiler & Tønnessen, 2009]. Research suggests possible association between intensity polarization and later success in world-class rowers [Guellich et al., 2009]. | Zones based on **Lactate Threshold** [Mader et al., 1976]. Low <85% LT, Moderate 85-105% LT, High >105% LT (common implementation). | **Optimizing endurance training.** Based on Seiler and Guellich's research on elite athletes [Seiler, 2010]. | **PAIesque implements polarized scoring** with user-configurable targets and achievement percentages. |
| **Rating of Perceived Exertion (RPE)** | **Subjective Intensity Scale**: The Borg Scales (e.g., 6-20 or 0-10) where you self-report how hard you feel you are working [Borg, 1982]. Recent research suggests weekly perceived exertion may be more sensitive to detecting variations in training load in runners than TRIMP [Pai et al., 2024]. | **Not heart rate based.** Correlates with heart rate and lactate. Validates subjective effort. | **Clinical settings, complementing HR data.** Used for a complete picture when HR monitoring is impractical. | **Context:** Even precise systems can be validated against RPE. It's a reminder that internal feeling matters alongside metrics. |

### 3. Key Insights and Summary

*   **Formula Transparency**: **PAIesque** is unique in providing fully disclosed formulas for four TRIMP variants, EWMA ACWR, polarized scoring, RHR, and HRV. The official **PAI** and **Strava** algorithms are proprietary "black boxes" [Nes et al., 2013; Strava, 2023], while **Fitbit** and **Garmin** publish their zone logic but not their full scoring engines [Fitbit, 2023; Garmin, 2023].
*   **Heart Rate Reserve (HRR) in Practice**: While **PAIesque, Fitbit, and Strava** all use the standard HRR (`Max HR - Resting HR`) [Karvonen et al., 1957], they apply it differently:
    *   **PAIesque**: Uses HRR as the core input to TRIMP formulas with **exponential weighting**, giving disproportionately more credit to high-intensity efforts [Banister, 1991; Stagno et al., 2007].
    *   **Fitbit**: Uses HRR to define fixed percentage zones for **linear point accrual** (1x or 2x) [Fitbit, 2023].
    *   **Strava**: Uses HRR as a normalization factor in a complex, **non-linear, exponential equation** based on TRIMP [Banister, 1991; Strava, 2023].
    *   **Garmin**: Offers the most user choice, including the gold-standard **Lactate Threshold** for athletes [Faude et al., 2009; Garmin, 2023].
*   **Scientific Validation**:
    *   **PAI**: Validated in the HUNT Study (n=39,298) over 26.2 years follow-up. ≥100 PAI weekly associated with reduced cardiovascular disease mortality risk [Nes et al., 2013; Kieffer et al., 2021].
    *   **EWMA ACWR**: Peer-reviewed research demonstrates EWMA model is more sensitive for detecting injury risk than rolling averages [Murray et al., 2017]. Very high ACWR (>2.0) associated with significantly increased injury risk (RR=6.52-21.28) [Carey et al., 2018].
    *   **Polarized Training**: Research on elite rowers shows intensity distribution with emphasis on low-intensity training and progressive polarization toward competition periods [Guellich et al., 2009; Seiler & Tønnessen, 2009].
    *   **TRIMP**: Foundational model in sports science [Banister, 1991], with recent research comparing its sensitivity to RPE for detecting training load variations [Pai et al., 2024].
*   **Purpose & Philosophy**: Systems are optimized for different goals:
    *   **Health Outcome (PAI, PAIesque)**: Use HRR to model cardiovascular stress linked to long-term mortality risk [Nes et al., 2013]. PAIesque adds recovery metrics (RHR/HRV) for comprehensive monitoring.
    *   **Guideline Adherence (Fitbit, Garmin)**: Use HRR/%Max HR to track time spent meeting public health activity recommendations (e.g., 150 min/week) [Garber et al., 2011].
    *   **Performance Management (Strava, Garmin, PAIesque)**: Use TRIMP, ACWR, and polarized metrics to quantify training load, monitor recovery, and optimize athletic performance [Banister, 1991; Murray et al., 2017].
*   **Access Models & Privacy**: There is a trade-off between convenience, privacy, and control:
    *   **Commercial/Proprietary (PAI/Mio, Fitbit, Garmin, Strava)**: Easier setup, integrated hardware/software, but often require specific devices, subscriptions, and may upload data to cloud services.
    *   **Open/Privacy-Focused (PAIesque)**: Free, transparent, and device-agnostic. **All data stays on device** — no cloud upload. Uses **Health Connect** (Android's standard health data platform) for privacy-preserving data access.

**Conclusion:** Choosing a system depends on whether your primary goal is **long-term health** (PAI/PAIesque), **meeting activity guidelines** (Fitbit/Garmin), or **athletic performance** (Strava/Garmin/PAIesque), and how much you value **transparency, privacy, and data control** (PAIesque) versus **convenience and ecosystem integration** (commercial platforms). Understanding the foundational HRR, TRIMP, and ACWR concepts reveals how most modern scores are interconnected evolutions of core exercise science principles, with varying levels of scientific validation and transparency.

### References

- **ACSM (2021).** ACSM's Guidelines for Exercise Testing and Prescription, 11th Edition. Wolters Kluwer.
- **Banister, E. W. (1991).** Modeling elite athletic performance. In: Physiological Testing of the High-Performance Athlete, pp. 403-424.
- **Borg, G. A. (1982).** Psychophysical bases of perceived exertion. Medicine & Science in Sports & Exercise, 14(5), 377-381.
- **Borresen, J. & Lambert, M. I. (2009).** The quantification of training load, the training response and the effect on performance. Sports Medicine, 39(9), 779-795.
- **Carey, D. L. et al. (2018).** Training loads and injury risk in Australian football—differing acute:chronic workload ratios with match participation. Journal of Science and Medicine in Sport, 21(12), 1215-1220.
- **Faude, O. et al. (2009).** Lactate threshold concepts: how valid are they? Sports Medicine, 39(6), 469-490.
- **Fitbit (2023).** Active Zone Minutes: What are they and how do they work? Fitbit Help Article.
- **Garber, C. E. et al. (2011).** Quantity and quality of exercise for developing and maintaining cardiorespiratory fitness. Medicine & Science in Sports & Exercise, 43(7), 1334-1359.
- **Garmin (2023).** What Are Intensity Minutes? Garmin Support Center.
- **Griffin, A. et al. (2021).** The association between the acute:chronic workload ratio and injury and its application in team sports: A systematic review. British Journal of Sports Medicine, 55(3), 145-152.
- **Guellich, A. et al. (2009).** The training of young and adult world-class rowers. Part 3: The influence of the training volume and intensity distribution on performance level. Deutsche Zeitschrift für Sportmedizin, 60(9), 269-276.
- **Karvonen, M. J. et al. (1957).** The effects of training on heart rate: a longitudinal study. Annales Medicinae Experimentalis et Biologiae Fenniae, 35(3), 307-315.
- **Kieffer, S. K. et al. (2021).** Personal Activity Intelligence and mortality in patients with cardiovascular disease. The Lancet Regional Health - Europe, 8, 100162.
- **Lolli, L. et al. (2019).** Mathematical coupling in the acute:chronic workload ratio. British Journal of Sports Medicine, 53(20), 1313-1314.
- **Mader, A. et al. (1976).** Lactate kinetics and anaerobic threshold. Sportmedizin, 27(4), 80-88.
- **Morton, R. H. et al. (1990).** Modeling human performance in running. Journal of Applied Physiology, 69(3), 1171-1177.
- **Murray, N. B. et al. (2017).** Calculating acute:chronic workload ratios using exponentially weighted moving averages provides a more sensitive indicator of injury likelihood than rolling averages. British Journal of Sports Medicine, 51(9), 749-754.
- **Nes, B. M. et al. (2013).** Personal Activity Intelligence (PAI): A new algorithm for monitoring physical activity. HUNT Study, n=39,298, 26.2 years follow-up.
- **Pai, S. et al. (2024).** Rating of perceived exertion and training load in runners. Journal of Sports Sciences, 42(1), 45-52.
- **Seiler, S. (2010).** What is best practice for training intensity and duration distribution in endurance athletes? International Journal of Sports Physiology and Performance, 5(3), 276-291.
- **Seiler, S. & Tønnessen, E. (2009).** Intervals, thresholds, and long slow distance. International Journal of Sports Physiology and Performance, 4(3), 387-391.
- **Stagno, K. M. et al. (2007).** A modified TRIMP to quantify the in-season training load of elite soccer players. Journal of Sports Sciences, 25(6), 629-634.
- **Strava (2023).** What is Relative Effort? Strava Support.
- **Swain, D. P. et al. (1994).** Target heart rates for the development of cardiorespiratory fitness. Medicine & Science in Sports & Exercise, 26(1), 112-116.
- **Tanaka, H. et al. (2001).** Age-predicted maximal heart rate revisited. Journal of the American College of Cardiology, 37(1), 153-156.

# For Developers: Setup & Building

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

## References & Research

- **Heart Rate Reserve Research**: [NTNU CERG](https://www.ntnu.edu/cerg)
- **Mia Health**: [by NTNU](https://miahealth.no/en/about-mia)
- **Original Study**: Nes et al. (The HUNT Study) - Cardiovascular Health Benefits

## License

MIT License

Copyright (c) 2025

*This implementation is provided for educational and research purposes based on publicly available scientific principles.*

## Contributing

Contributions are welcome! Please feel free to submit pull requests or open issues for:

- Bug fixes
- Performance improvements
- Enhanced documentation
- Translations
- Gadgetbridge integration progress

---

**Maintainer**: OJ Random  
**License**: MIT  
**Status**: Active Development

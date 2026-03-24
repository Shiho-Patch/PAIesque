# PAIesque: A Privacy-Focused Comprehensive Fitness Tracking Application

PAIesque is a privacy-focused Android application for fitness tracking and recovery monitoring. It implements multiple scientific models (TRIMP, iTRIMP, PAI-like, LT-TRIMP) to quantify training load and tracks recovery metrics (RHR, HRV) using local data from Health Connect. All calculations are performed on-device, no personal data is uploaded, and formulas are fully documented with scientific references. The app translates complex sports science concepts into a usable mobile application and could serve as a model example of a data-driven, privacy-respecting fitness tool.

<div align="center">

|                                                                                                                                            Main Screen                                                                                                                                            |                                                                                                                                          Main Screen                                                                                                                                          |                                                                                                                                               Profile                                                                                                                                               |                                                                                                                                               TRIMP Formula                                                                                                                                               |                                                                                                                                              Polarized Zone                                                                                                                                              |                                                                                                                                      ACWR Settings                                                                                                                                       |                                                                                                                                  Sleep Measurment Time                                                                                                                                  |
|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|
| <a href="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/01.png" target="_blank"><img src="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/01.png" width="150"></a> | <a href="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/02.png" target="_blank"><img src="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/02.png" width="150"></a> | <a href="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/03.png" target="_blank"><img src="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/03.png" width="150"></a> | <a href="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/04.png" target="_blank"><img src="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/04.png" width="150"></a> | <a href="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/05.png" target="_blank"><img src="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/05.png" width="150"></a> | <a href="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/06.png" target="_blank"><img src="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/06.png" width="150"></a> | <a href="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/07.png" target="_blank"><img src="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/07.png" width="150"></a> |
|                                                                                                                                             *TRIMP, ACWR, HRR*                                                                                                                                             |                                                                                                                                          *RHR*                                                                                                                                          |                                                                                                                                              *Global Settings*                                                                                                                                              |                                                                                                                                             *Banister*                                                                                                                                              |                                                                                                                                             *Target Settings*                                                                                                                                             |                                                                                                                                       *EWMA Windows*                                                                                                                                        |                                                                                                                                     *RHR/HRV Time*                                                                                                                                      |

</div>[format.html](../../dev/format.html)

## Installation

### 1. Prerequisite - Gadgetbridge

#### a. Install and configure [Gadgetbridge](https://f-droid.org/packages/nodomain.freeyourgadget.gadgetbridge/)

...to read heart rate data from your fitness tracker / wearable, and to write it into Health Connect.

#### b. Enable automatic Export

<div align="center">

|                                                                                                                                           Gadgetbridge                                                                                                                                            |                                                                                                                                           Gadgetbridge                                                                                                                                            |                                                                                                                                           Gadgetbridge                                                                                                                                            |                                                                                                                                           Gadgetbridge                                                                                                                                            |                                                                                                                                           Gadgetbridge                                                                                                                                            |                                                                                                                                             PAIesque                                                                                                                                              |
|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|
| <a href="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/09.png" target="_blank"><img src="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/09.png" width="150"></a> | <a href="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/10.png" target="_blank"><img src="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/10.png" width="150"></a> | <a href="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/11.png" target="_blank"><img src="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/11.png" width="150"></a> | <a href="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/12.png" target="_blank"><img src="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/12.png" width="150"></a> | <a href="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/13.png" target="_blank"><img src="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/13.png" width="150"></a> | <a href="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/14.png" target="_blank"><img src="https://framagit.org/ojrandom/paiesque/-/raw/main/fastlane/metadata/android/en-US/images/phoneScreenshots/14.png" width="150"></a> |
|                                                                                                                                          *Open Settings*                                                                                                                                          |                                                                                                                                        *Open External Integration*                                                                                                                                         |                                                                                                                                    *Open Health Connect*                                                                                                                                    |                                                                                                                                    *Health Connect*                                                                                                                                     |                                                                                                                                       *Open Select Devices*                                                                                                                                        |                                                                                                                                      *Import into PAIesque*                                                                                                                                       |

</div>

### 2. For Users: Install the App

Cardiovascular Fitness Tracker is available on [**F-Droid**](https://f-droid.org/packages/org.ojrandom.paiesque/) - the free and open-source app store:

[<img src="https://fdroid.gitlab.io/artwork/badge/get-it-on.png" alt="Get it on F-Droid" height="80">](https://f-droid.org/packages/org.ojrandom.paiesque/)

**Recommended for most users** - automatic updates, verified builds, and easy installation.

--As an alternative to F-Droid, you could use apps like-- [Obtainium](https://f-droid.org/de/packages/dev.imranr.obtainium.fdroid/). Due to performance issues there are no apk's available for download at codeberg at the moment.

### 3. For Developers: Build from Source

If you want to contribute, test development versions, or customize the app:

```
git clone https://codeberg.org/ojrandom/paiesque
```
or
```
git clone https://framagit.org/ojrandom/paiesque
```
then build
```
cd paiesque
./gradlew assembleDebug
```


## Application Overview

**1. Core Features & Functionality**

**Training Load Analysis:**
- **Banister TRIMP:** Exponential model with sex-specific coefficients
- **iTRIMP:** Individualized version using fitness-based parameters
- **LT-TRIMP (Cheng):** Custom implementation using Lactate Threshold as breakpoint
- **PAI-like:** Health-outcome-focused metric scaled to 100-point weekly target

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

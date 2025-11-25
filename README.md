_# PAIesque for Android

A standalone Android application that
calculates [Personal Activity Intelligence](https://www.ntnu.edu/cerg/personal-activity-intelligence) (
PAI) scores and
resting heart rate (RHR) from heart rate data collected from various fitness trackers and
smartwatches through [Gadgetbridge](https://gadgetbridge.org/).

[Screenshots](https://codeberg.org/ojrandom/paiesque/wiki)

<div align="center">

|                                                                                                                                            Main Screen                                                                                                                                            |                                                                                                                                          Intensity Zones                                                                                                                                          |                                                                                                                                               Trend                                                                                                                                               |                                                                                                                                               Trend                                                                                                                                               |                                                                                                                                              Devices                                                                                                                                              |                                                                                                                                           PAI Settings                                                                                                                                            |                                                                                                                                           RHR Settings                                                                                                                                            |
|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|
| <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/01.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/01.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/02.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/02.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/03.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/03.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/04.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/04.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/05.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/05.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/06.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/06.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/07.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/07.png" width="150"></a> |
|                                                                                                                                             *Summary*                                                                                                                                             |                                                                                                                                          *Zone Analysis*                                                                                                                                          |                                                                                                                                              *7-day*                                                                                                                                              |                                                                                                                                             *30-day*                                                                                                                                              |                                                                                                                                             *Devices*                                                                                                                                             |                                                                                                                                       *Heart Rate Reserve*                                                                                                                                        |                                                                                                                                       *RHR Masurement Time*                                                                                                                                       |

</div>

## Prerequisite - Gadgetbridge

### a. Install and configure [Gadgetbridge](https://f-droid.org/packages/nodomain.freeyourgadget.gadgetbridge/)

...to read heart rate data from your fitness tracker / wearable.

### 2. Enable automatic Export

<div align="center">

|                                                                                                                                            Main Screen                                                                                                                                            |                                                                                                                                          Intensity Zones                                                                                                                                          |                                                                                                                                               Trend                                                                                                                                               |                                                                                                                                              Devices                                                                                                                                              |                                                                                                                                           PAI Settings                                                                                                                                            |                                                                                                                                           RHR Settings                                                                                                                                            |
|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|
| <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/09.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/09.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/10.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/10.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/11.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/11.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/12.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/12.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/13.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/13.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/14.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/14.png" width="150"></a> |
|                                                                                                                                             *Summary*                                                                                                                                             |                                                                                                                                          *Zone Analysis*                                                                                                                                          |                                                                                                                                              *7-day*                                                                                                                                              |                                                                                                                                             *Devices*                                                                                                                                             |                                                                                                                                       *Heart Rate Reserve*                                                                                                                                        |                                                                                                                                      *RHR Measurement Time*                                                                                                                                       |

</div>

## Installation

### 1. Prerequisite - Gadgetbridge

#### a. Install and configure [Gadgetbridge](https://f-droid.org/packages/nodomain.freeyourgadget.gadgetbridge/)

...to read heart rate data from your fitness tracker / wearable.

#### b. Enable automatic Export

<div align="center">

|                                                                                                                                           Gadgetbridge                                                                                                                                            |                                                                                                                                           Gadgetbridge                                                                                                                                            |                                                                                                                                           Gadgetbridge                                                                                                                                            |                                                                                                                                           Gadgetbridge                                                                                                                                            |                                                                                                                                           Gadgetbridge                                                                                                                                            |                                                                                                                                             PAIesque                                                                                                                                              |
|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|
| <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/09.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/09.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/10.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/10.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/11.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/11.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/12.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/12.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/13.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/13.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/14.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/14.png" width="150"></a> |
|                                                                                                                                          *Open Settings*                                                                                                                                          |                                                                                                                                        *Open Automations*                                                                                                                                         |                                                                                                                                    *Open Auto export database*                                                                                                                                    |                                                                                                                                    *Enable + Export Location*                                                                                                                                     |                                                                                                                                       *Run AutoExport Now*                                                                                                                                        |                                                                                                                                    *RHR Import into PAIesque*                                                                                                                                     |

</div>

### 2. For Users: Install PAIesque

PAIesque is available on [**F-Droid**](https://f-droid.org/packages/org.ojrandom.paiesque/) - the
free and open-source app store:

[<img src="https://fdroid.gitlab.io/artwork/badge/get-it-on.png" alt="Get it on F-Droid" height="80">](https://f-droid.org/packages/org.ojrandom.paiesque/)

**Recommended for most users** - automatic updates, verified builds, and easy installation.

As an alternative to F-Droid, you could use apps
like [Obtainium](https://f-droid.org/de/packages/dev.imranr.obtainium.fdroid/).

### For Developers: Build from Source

If you want to contribute, test development versions, or customize the app:

```
git clone https://codeberg.org/ojrandom/paiesque
cd paiesque
./gradlew assembleDebug
```

## Overview

PAIesque focuses on two key health metrics:

- **PAI Calculation**: Personal Activity Intelligence scores based on NTNU's research-backed
  methodology
- **RHR Analysis**: Resting heart rate tracking and trends from your device data

**Personal Activity Intelligence (PAI)** is a scientifically validated health metric developed by
the Norwegian University of Science and Technology (NTNU). The research shows that maintaining **100
PAI per week** can significantly reduce cardiovascular disease risk and promote longer lifespan.

### Research-Backed Methodology

This implementation follows the research principles from the **[NTNU Cardiac Exercise Research
Group](https://www.ntnu.edu/cerg) (CERG)**:

- **Primary Research**: Based on the Nord-Trøndelag Health Study (HUNT) tracking over 45,000
  participants
- **Independent Validation**: Confirmed in the Aerobics Center Longitudinal Study with 56,000
  participants followed for 15 years
- **Health Benefits**: Maintaining 100+ PAI weekly is associated with reduced cardiovascular disease
  risk

> **Disclaimer**: This is an independent implementation based on published research principles. It
> is not affiliated with or endorsed by NTNU CERG. For official PAI scores, use authorized
> applications.

## Why Choose PAIesque?

### Universal Standard Across Devices

- **Device Independence**: Get consistent PAI scores regardless of your fitness tracker model
- **Manufacturer-Agnostic**: Works with any device supported by Gadgetbridge (Amazfit, Fitbit,
  Huawei, Xiaomi, and many more)
- **Data Consistency**: Same calculation method applied to all your historical data

### Open & Transparent

- **Open Source**: Full visibility into the algorithms and calculations
- **No Black Box**: Understand exactly how your scores are calculated
- **Community-Driven**: Developed openly with community input and review

### Privacy-First

- **Local Processing**: All calculations happen in your device - no cloud dependency
- **Your Data Stays Yours**: Heart rate data never leaves your phone
- **Offline Capable**: Works completely without internet connection

## Features

- **Research-backed PAI calculation** using NTNU CERG methodology
- **Device-agnostic scoring** - consistent across all supported trackers
- **Open source transparency** - no hidden algorithms
- **Local data processing** - complete privacy and offline functionality
- 7-day rolling PAI score with 100 PAI weekly target
- Personalized heart rate zones based on your Resting HR and Max HR
- Scientific resting heart rate calculation with adaptive algorithm
- Import data from Gadgetbridge
- No daily PAI cap (unlimited points per day)
- Dark/light theme support

## Tested Devices & Wearables

PAIesque works with any device supported by Gadgetbridge. The following devices have been
specifically tested:

### Confirmed Working

- **Garmin**: Fenix 7 Pr
- **Amazfit**: Bip U, Band 5/7, Active 2 (Round)
- **Xiaomi**: Mi Smart Band 6
- **Huawei**: Watch Fit 4 Pro
- **Colmi**: R09, R02

### 🌐 All Gadgetbridge-Compatible Devices

Since PAIesque uses Gadgetbridge for data import, it should work
with [all 100+ devices supported by Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge/wiki/Devices).

Want to **add your device**? Test PAIesque with your wearable and

- open an [issue](https://codeberg.org/ojrandom/paiesque/issues), or
- submit a merge request via git

to update this list!.

### Bonus Privacy

Devices that allow you to disable Bluetooth to prevent tracking:

- Amazfit Active 2 (Round)

Use [BLE Radar](https://f-droid.org/packages/f.cking.software/) to check what data your devices
broadcast.

## Data Flow

```
Your fitness tracker
    ↓ (read by Gadgetbridge)
Gadgetbridge.db
    ↓ (file copy by PAIesque)
gadgetbridge.db (read-only)
    ↓ (data sync by PAIesque)  
paiesque.db (read-write)
    ├── Heart rate data
    ├── PAI calculations  
    ├── RHR calculations
    └── App settings
```

## Calculation Details (PAI)

### Scientific Foundation

The PAI algorithm translates physiological stress on the cardiovascular system (heart rate over
time) into a quantified score based on the relationship between heart rate reserve (HRR) and
mortality risk reduction.

### Core Formula

PAI is calculated using **Heart Rate Reserve (HRR)** intensity:

Heart Rate Reserve

    HRR = maxHR - RHR

Intensity

    Intensity = (HR - RHR) / (maxHR - RHR)

*HR... heart rate*  
*RHR... resting heart rate*  
*maxHR... maximum heart rate*  
*HRR... heart rate reserve*

### Intensity to PAI Mapping

| Intensity Band | PAI per Minute |
|----------------|----------------|
| < 50% HRR      | 0.0            |
| 50-59% HRR     | 0.2            |
| 60-69% HRR     | 0.5            |
| 70-79% HRR     | 1.0            |
| 80-89% HRR     | 1.5            |
| ≥90% HRR       | 2.0            |

### Daily and Weekly Calculation

- **Daily PAI**: Sum of all second-by-second PAI points
- **7-Day PAI**: Rolling sum of last 7 days' PAI scores

### Implementing Core Classes

- [PAICalculator.java](https://codeberg.org/ojrandom/paiesque/src/branch/main/app/src/main/java/org/ojrandom/paiesque/pai/PAICalculator.java)
- [SimpleRHRCalculator.java](https://codeberg.org/ojrandom/paiesque/src/branch/main/app/src/main/java/org/ojrandom/paiesque/rhr/SimpleRHRCalculator.java)

## Comparison with Other Training Systems

### How PAI Differs from Traditional Zone Training

While PAI uses intensity zones similar to Polar, Garmin, and other training systems, there are key
differences in purpose and methodology:

| Aspect           | PAI (This App)                       | Traditional Training Apps                           |
|------------------|--------------------------------------|-----------------------------------------------------|
| **Primary Goal** | Long-term health risk reduction      | Performance optimization                            |
| **Scoring**      | Single weekly score (100 PAI target) | Multiple metrics (VO₂ max, training load, recovery) |
| **Timeframe**    | 7-day rolling window                 | Daily, weekly, and session-based                    |
| **Focus**        | Cardiovascular health benefits       | Athletic performance & recovery                     |
| **Simplicity**   | One number to track                  | Multiple metrics to interpret                       |

### Complementary Approach

PAI complements rather than replaces traditional training analysis. While Garmin's training load
focuses on optimizing performance and Polar's running index targets race predictions, PAI provides a
simple, research-backed metric for overall cardiovascular health that's easy to understand and track
long-term.

## Similar products

- [Mia Health by NTNU](https://miahealth.no/en/about-mia), from September 2024, PAI in the Mia
  Health app is replaced by a new algorithm, AQ (Activity Quotient), requires a
  paid [subscription](https://signup.miahealth.no/en)
- [Strava's fitness score](https://support.strava.com/hc/en-us/articles/360032451811-Fitness),
  requires a
  paid [subscription](https://support.strava.com/hc/en-us/articles/216917657-Strava-Subscription-Features)
- [Intensity Minutes](https://www.garmin.com/en-US/garmin-technology/health-science/intensity-minutes/)
  of Garmin. They supported the PAI once.

## Gadgetbridge Integration

The [PAI calculator](https://codeberg.org/ojrandom/paiesque/src/branch/main/app/src/main/java/org/ojrandom/paiesque/pai/PAICalculator.java)
used in PAIesque could be an candidate for Gadgetbridge integration.

There's was a feature request to add PAI support to
Gadgetbridge: [Add support to PAI Health](https://codeberg.org/Freeyourgadget/Gadgetbridge/issues/1905)

### Why a Unified PAI Standard Matters

This PAI calculator addresses a critical gap in wearable ecosystems: **consistent health scoring
across different devices**. Unlike manufacturer-specific solutions that lock you into proprietary
ecosystems, PAIesque provides:

- **Cross-Platform Consistency**: Same PAI calculation whether you switch from Amazfit to Huawei to
  Fitbit
- **Historical Comparability**: Compare your fitness progress even when changing devices
- **No Vendor Lock-in**: Your health data shouldn't be trapped in proprietary platforms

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

## References & Research

- **Official PAI Research**: [NTNU CERG PAI Page](https://www.ntnu.edu/cerg/pai)
- **Mia Health**: [by NTNU](https://miahealth.no/en/about-mia), from September 2024, PAI in the Mia
  Health app is replaced by a new algorithm, AQ (Activity Quotient)
- **Original Study**: Nes et al. (The HUNT Study) - Cardiovascular Health Benefits

## License

MIT License

Copyright (c) 2025 PAIesque Android

*PAI® is a registered trademark. This implementation is provided for educational and research
purposes based on publicly available scientific principles from NTNU CERG.*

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

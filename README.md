# Cardiovascular Fitness Tracker for Android

A standalone Android application that calculates a **personal cardiovascular fitness score and tracks your Resting Heart Rate (RHR)**, using methodologies inspired by peer-reviewed scientific research. It uses heart rate data collected from various fitness trackers and smartwatches through [Gadgetbridge](https://gadgetbridge.org/).

The fitness score is based on principles developed by the **[NTNU Cardiac Exercise Research Group](https://www.ntnu.edu/cerg) (CERG)**, stemming from their studies on heart rate reserve and long-term health. This research is the foundation for the [Personal Activity Intelligence (PAI)](https://www.ntnu.edu/cerg/personal-activity-intelligence) metric.

**Note:** This is an independent, community-developed implementation based on public scientific principles. Results may differ from official calculations, and it is not affiliated with or endorsed by NTNU CERG.

[Screenshots](https://codeberg.org/ojrandom/paiesque/wiki)

<div align="center">

|                                                                                                                                            Main Screen                                                                                                                                            |                                                                                                                                          Intensity Zones                                                                                                                                          |                                                                                                                                               Trend                                                                                                                                               |                                                                                                                                               Trend                                                                                                                                               |                                                                                                                                              Devices                                                                                                                                              |                                                                                                                                           PAI Settings                                                                                                                                            |                                                                                                                                           RHR Settings                                                                                                                                            |
|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------:|
| <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/01.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/01.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/02.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/02.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/03.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/03.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/04.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/04.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/05.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/05.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/06.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/06.png" width="150"></a> | <a href="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/07.png" target="_blank"><img src="https://codeberg.org/ojrandom/paiesque/raw/branch/main/fastlane/metadata/android/en-US/images/phoneScreenshots/07.png" width="150"></a> |
|                                                                                                                                             *Summary*                                                                                                                                             |                                                                                                                                          *Zone Analysis*                                                                                                                                          |                                                                                                                                              *7-day*                                                                                                                                              |                                                                                                                                             *30-day*                                                                                                                                              |                                                                                                                                             *Devices*                                                                                                                                             |                                                                                                                                       *Heart Rate Reserve*                                                                                                                                        |                                                                                                                                       *RHR Masurement Time*                                                                                                                                       |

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
|                                                                                                                                          *Open Settings*                                                                                                                                          |                                                                                                                                        *Open Automations*                                                                                                                                         |                                                                                                                                    *Open Auto export database*                                                                                                                                    |                                                                                                                                    *Enable + Export Location*                                                                                                                                     |                                                                                                                                       *Run AutoExport Now*                                                                                                                                        |                                                                                                                                      *Import into PAIesque*                                                                                                                                       |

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


## Overview

This application focuses on two key health metrics:

- **Cardiovascular Fitness Score**: A science-inspired score calculated using principles from heart rate reserve research.
- **RHR Analysis**: Resting heart rate tracking and trends from your device data.

### Research-Backed Methodology

This implementation follows research principles from the **[NTNU Cardiac Exercise Research Group](https://www.ntnu.edu/cerg) (CERG)**:

- **Primary Research**: Based on studies like the Nord-Trøndelag Health Study (HUNT).
- **Core Principle**: Translating heart rate reserve (HRR) into a quantifiable health metric.
- **Health Context**: Maintaining regular cardiovascular activity is associated with reduced long-term health risks.

> **Disclaimer**: This is an independent implementation based on published research principles. It is not affiliated with or endorsed by NTNU CERG. For official PAI scores, use authorized applications. *PAI® is a registered trademark.*

## Why Choose This App?

### Universal Standard Across Devices

- **Device Independence**: Get consistent scores regardless of your fitness tracker model.
- **Manufacturer-Agnostic**: Works with any device supported by Gadgetbridge (Amazfit, Fitbit, Huawei, Xiaomi, and many more).
- **Data Consistency**: Same calculation method applied to all your historical data.

### Open & Transparent

- **Open Source**: Full visibility into the algorithms and calculations.
- **No Black Box**: Understand exactly how your scores are calculated.
- **Community-Driven**: Developed openly with community input and review.

### Privacy-First

- **Local Processing**: All calculations happen on your device—no cloud dependency.
- **Your Data Stays Yours**: Heart rate data never leaves your phone.
- **Offline Capable**: Works completely without an internet connection.

## Features

- **Science-inspired fitness score** based on heart rate reserve methodology.
- **Device-agnostic scoring**—consistent across all supported trackers.
- **Open source transparency**—no hidden algorithms.
- **Local data processing**—complete privacy and offline functionality.
- 7-day rolling score tracking.
- Personalized heart rate zones based on your Resting HR and Max HR.
- Scientific resting heart rate calculation with adaptive algorithm.
- Import data from Gadgetbridge.
- Dark/light theme support.

## Tested Devices & Wearables

This app works with any device supported by Gadgetbridge. The following devices have been specifically tested:

### Confirmed Working

- **Garmin**: Fenix 7 Pro
- **Amazfit**: Bip U, Band 5/7, Active 2 (Round)
- **Xiaomi**: Mi Smart Band 6
- **Huawei**: Watch Fit 4 Pro
- **Colmi**: R09, R02

### 🌐 All Gadgetbridge-Compatible Devices

Since the app uses Gadgetbridge for data import, it should work with [all 100+ devices supported by Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge/wiki/Devices).

Want to **add your device**? Test the app with your wearable and:
- open an [issue](https://codeberg.org/ojrandom/paiesque/issues), or
- submit a merge request via git to update this list!

### Bonus Privacy

Devices that allow you to disable Bluetooth to prevent tracking:
- Amazfit Active 2 (Round)

Use [BLE Radar](https://f-droid.org/packages/f.cking.software/) to check what data your devices broadcast.

## Data Flow

```
Your fitness tracker
    ↓ (read by Gadgetbridge)
Gadgetbridge.db
    ↓ (file copy by app)
gadgetbridge.db (read-only)
    ↓ (data sync by app)  
app.db (read-write)
    ├── Heart rate data
    ├── Fitness score calculations 
    ├── RHR calculations
    └── App settings
```


## Calculation Details

### Scientific Foundation

The score algorithm translates physiological stress on the cardiovascular system (heart rate over time) into a quantified metric based on the relationship between heart rate reserve (HRR) and activity.

### Core Formula

The score is calculated using **Heart Rate Reserve** (HRR) **Intensity**:

Heart Rate Reserve

    HRR = maxHR - RHR

Intensity

    Intensity = (HR - RHR) / (maxHR - RHR)

*HR... heart rate*  
*RHR... resting heart rate*  
*maxHR... maximum heart rate*  
*HRR... heart rate reserve*

### Intensity to Points Mapping

| Intensity Band | Points per Minute |
|----------------|----------------|
| < 50% HRR      | 0.0            |
| 50-59% HRR     | 0.2            |
| 60-69% HRR     | 0.5            |
| 70-79% HRR     | 1.0            |
| 80-89% HRR     | 1.5            |
| ≥90% HRR       | 2.0            |

### Daily and Weekly Calculation

- **Daily Points**: Sum of all second-by-second points.
- **7-Day Score**: Rolling sum of the last 7 days' points.

### Core Algorithm of Fitness Score

```mermaid
flowchart TD
    Start[Start with HR Data] --> Pairs[Process HR Point Pairs]
    
    Pairs --> ForEach[For each consecutive pair A→B]
    
    ForEach --> Check{Is time gap valid?<br>0 < seconds ≤ 300}
    
    Check -->|NO<br>Too large or zero| Skip[Skip: Invalid interval]
    
    Check -->|YES<br>Valid range| Math[Math Operations:<br>• HR change per second<br>• Find zone boundaries crossed]
    
    Skip --> NextCheck{More pairs?}
    
    Math --> Split[Split at boundaries<br>Where HR changes zones]
    
    Split --> Distribute[Add time to<br>each zone bucket]
    
    Distribute --> NextCheck
    
    NextCheck -->|YES| ForEach
    
    NextCheck -->|NO| Multiply[Final Calculation:<br>Zone time × PAI rate]
    
    Multiply --> Result[Output: DailyPAIResult<br>with total + breakdown]
    
    style Skip fill:#ffebee,stroke:#c62828
    style Math fill:#e8f5e8,stroke:#2e7d32
    style Check fill:#fff3e0,stroke:#f57c00
```

### How It Works- Example Calculation

```mermaid
flowchart LR
    subgraph InputData [Input Data]
        HR1[HR: 130 bpm<br>Time: 10:00]
        HR2[HR: 160 bpm<br>Time: 10:02]
    end
    
    subgraph Processing [Processing]
        TimeDiff[Time: 120 seconds<br>ΔHR: +30 bpm]
        Math[HR/sec: 0.25 bps<br>Boundaries: 144, 158]
    end
    
    subgraph Output [Time Distribution]
        Zone1[Zone 2: 56s<br>130→144 bpm]
        Zone2[Zone 3: 56s<br>144→158 bpm]
        Zone3[Zone 4: 8s<br>158→160 bpm]
    end
    
    subgraph Final [PAI Calculation]
        Calc[56s × 0.00833 +<br>56s × 0.01667 +<br>8s × 0.025]
        Total[Total: 1.67 PAI]
    end
    
    InputData --> Processing
    Processing --> Output
    Output --> Final
```

### Implementing Core Classes

- [PAICalculator.java](https://codeberg.org/ojrandom/paiesque/src/branch/main/app/src/main/java/org/ojrandom/paiesque/pai/PAICalculator.java)
- [SimpleRHRCalculator.java](https://codeberg.org/ojrandom/paiesque/src/branch/main/app/src/main/java/org/ojrandom/paiesque/rhr/SimpleRHRCalculator.java)

## Comparison with Other Training Systems

While the calculation uses intensity zones similar to other systems, there are key differences in purpose:

| Aspect           | This App                         | Traditional Training Apps          |
|------------------|----------------------------------|------------------------------------|
| **Primary Goal** | Long-term health awareness       | Performance optimization           |
| **Scoring**      | Single weekly health score       | Multiple performance metrics       |
| **Timeframe**    | 7-day rolling window             | Daily, weekly, and session-based   |
| **Focus**        | Cardiovascular health awareness  | Athletic performance & recovery    |

## Similar Products

- [Mia Health by NTNU](https://miahealth.no/en/about-mia) (Note: Uses a newer AQ algorithm)
- [Strava's fitness score](https://support.strava.com/hc/en-us/articles/360032451811-Fitness)
- [Garmin's Intensity Minutes](https://www.garmin.com/en-US/garmin-technology/health-science/intensity-minutes/)

## Gadgetbridge Integration

The [core calculation class](https://codeberg.org/ojrandom/paiesque/src/branch/main/app/src/main/java/org/ojrandom/paiesque/pai/PAICalculator.java) could be a candidate for Gadgetbridge integration. There was a feature request to add similar functionality to Gadgetbridge: [Add support to PAI Health](https://codeberg.org/Freeyourgadget/Gadgetbridge/issues/1905).

### Why a Consistent Standard Matters

This calculator addresses a gap in wearable ecosystems: consistent health scoring across different devices. Unlike manufacturer-specific solutions, this app provides:

- **Cross-Platform Consistency**: Same calculation whether you switch devices.
- **Historical Comparability**: Compare your fitness progress even when changing devices.
- **No Vendor Lock-in**: Your health data isn't trapped in proprietary platforms.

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

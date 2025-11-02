# PAIesque for Android

A standalone Android application that calculates Personal Activity Intelligence (PAI) scores and resting heart rate (RHR) from heart rate data imported via Gadgetbridge.

## 📋 Overview

PAIesque is a self-contained Android app that processes heart rate data collected from various fitness trackers and smartwatches through Gadgetbridge. The app focuses on two key health metrics:

- PAI Calculation: Personal Activity Intelligence scores based on NTNU's research
- RHR Analysis: Resting heart rate tracking and trends from your device data

**Personal Activity Intelligence (PAI)** is a scientifically validated health metric that translates heart rate data into a simple weekly score. The research shows that maintaining **100 PAI per week** can significantly reduce cardiovascular disease risk.

This implementation provides:
- ✅ **Standalone PAI calculation engine**
- ✅ **7-day rolling PAI scores**
- ✅ **Optimized performance** with smart interpolation
- ✅ **Clean, documented API** for easy integration
- ✅ **Ideal for Gadgetbridge integration** (see below)

> **Disclaimer**: This is an independent implementation based on published research principles. It is not affiliated with or endorsed by NTNU CERG. For official PAI scores, use authorized applications.

## Data Flow

Your fitness tracker → Gadgetbridge → PAIesque → PAI + RHR Analysis

The app imports heart rate data exported from Gadgetbridge, which supports a wide range of devices including Amazfit, Fitbit, Huawei, Xiaomi, and many other fitness trackers and smartwatches.

## 🧮 Calculation Details (PAI)

### Core Formula
PAI is calculated using **Heart Rate Reserve (HRR)** intensity:

    Intensity = (HR - restingHR) / (maxHR - restingHR)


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
- **Daily PAI**: Sum of all second-by-second PAI points (capped at 75 PAI/day)
- **7-Day PAI**: Rolling sum of last 7 days' PAI scores
- **Target**: Maintain ≥100 PAI per week for optimal health benefits

## 🚀 Integration

### Basic Usage

```java
// Initialize calculator with user's physiological data
PAICalculator calculator = new PAICalculator(
    60,   // resting HR (bpm)
    180,  // max HR (bpm) 
    false // experimental time decay (optional)
);

// Calculate from heart rate data
List<Map<String, String>> results = calculator.calculateRollingPAI(heartRateData);

// Results contain daily and rolling PAI scores
for (Map<String, String> day : results) {
    String date = day.get("date");        // "2023-12-01"
    String dailyPai = day.get("pai_day"); // "45"
    String weeklyPai = day.get("pai_7_day"); // "128"
}
```

## Data Format

Input data should contain:
- `TIMESTAMP`: Unix epoch seconds
- `HEART_RATE`: Heart rate in BPM

The results include:
- `date`: The calendar date (YYYY-MM-DD)
- `pai_day`: PAI points earned on that day
- `pai_7_day`: Rolling 7-day PAI total

## Gadgetbridge Integration

This PAI calculator could be an ideal candidate for Gadgetbridge integration!

### Current Status
There's was a feature request to add PAI support to Gadgetbridge:
[Add support to PAI Health](https://codeberg.org/Freeyourgadget/Gadgetbridge/issues/1905)

### Why This Implementation?
- **Lightweight** and efficient for resource-constrained environments
- **Standalone** with no external dependencies
- **Well-tested** calculation logic
- **Easy to integrate** into existing Gadgetbridge data pipelines

### Potential Integration Points
1. **Device-specific PAI calculation** for wearables that don't compute PAI locally
2. **Cross-platform PAI tracking** for devices without official PAI support
3. **Historical PAI analysis** using stored heart rate data

## Setup & Building

### Prerequisites
- Android Studio (latest version recommended)
- JDK 11 or higher
- Android SDK Platform 33 or higher
- Git

### Installation

#### Clone the repository

    git clone https://codeberg.org/ojrandom/paiesque
    cd paiesque

#### Open in Android Studio

    android-studio .

#### Or build from command line

    ./gradlew assembleDebug

## Technical Details

### Algorithm Features
- **Heart Rate Reserve-based** intensity calculation
- **Linear interpolation** for missing data
- **7-day rolling window** with proper gap handling

## References & Research

- **Official PAI Research**: [NTNU CERG PAI Page](https://www.ntnu.edu/cerg/pai)
- **PAI Health**: [Official PAI Health Website](https://www.paihealth.com)
- **Original Study**: Nes et al. (The HUNT Study) - Cardiovascular Health Benefits

## License

MIT License

Copyright (c) 2025 PAIesque Android

*PAI® is a registered trademark. This implementation is provided for educational and research purposes.*

## Contributing

Contributions are welcome! Please feel free to submit pull requests or open issues for:
- Bug fixes
- Performance improvements
- Enhanced documentation
- Gadgetbridge integration progress

---

**Maintainer**: OJ Random  
**License**: MIT  
**Status**: Active Development

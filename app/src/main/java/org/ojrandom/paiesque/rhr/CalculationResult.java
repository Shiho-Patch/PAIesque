package org.ojrandom.paiesque.rhr;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class CalculationResult {
    public List<Map<String, String>> rollingPAI = new ArrayList<>();
    public Map<LocalDate, Integer> dailyRHR = new HashMap<>();
    public List<Map<String, String>> heartRates = new ArrayList<>();
    public int rhrValue = 0;
    public int lastWeekRHR = 0;
    public int lastMonthRHR = 0;
    public int currentBaselineRHR = 0;
    public List<String> errorMessages = new ArrayList<>();
}
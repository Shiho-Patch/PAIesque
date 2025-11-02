package org.ojrandom.paiesque.data;

import android.util.Log;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class CSVHandler {
    private static final String TAG = "CSVHandler";

    public boolean writeCSV(File file, List<Map<String, String>> data) {
        Log.i(TAG, "writeCSV called for file: " + file.getAbsolutePath() +
                " with " + (data != null ? data.size() : 0) + " rows");

        if (file == null) {
            Log.e(TAG, "File parameter is null");
            return false;
        }

        if (data == null || data.isEmpty()) {
            Log.w(TAG, "No data provided to writeCSV, creating empty file: " + file.getAbsolutePath());
            return createEmptyFile(file);
        }

        // Ensure directory exists
        File parentDir = file.getParentFile();
        if (parentDir != null && !parentDir.exists() && !parentDir.mkdirs()) {
            Log.e(TAG, "Failed to create directory: " + parentDir.getAbsolutePath());
            return false;
        }

        try (BufferedWriter writer = new BufferedWriter(new FileWriter(file))) {
            Map<String, String> firstRow = data.get(0);
            List<String> headers = new ArrayList<>(firstRow.keySet());

            Log.d(TAG, "Writing CSV with headers: " + headers);

            writeEscapedLine(writer, headers);

            List<String> rowValues = new ArrayList<>(headers.size());
            int rowsWritten = 0;

            for (Map<String, String> rowMap : data) {
                rowValues.clear();

                for (String header : headers) {
                    String value = rowMap.get(header);
                    if (value == null) {
                        Log.w(TAG, "Null value found for header '" + header + "' in row " + rowsWritten);
                    }
                    rowValues.add(value != null ? value : "");
                }
                writeEscapedLine(writer, rowValues);
                rowsWritten++;
            }

            Log.i(TAG, "Successfully wrote " + rowsWritten + " rows to " + file.getAbsolutePath());
            return true;

        } catch (IOException e) {
            Log.e(TAG, "Failed to write CSV file: " + file.getAbsolutePath(), e);
            return false;
        } catch (Exception e) {
            Log.e(TAG, "Unexpected error writing CSV: " + file.getAbsolutePath(), e);
            return false;
        }
    }

    public boolean appendToCSV(File file, List<Map<String, String>> newData) {
        Log.i(TAG, "appendToCSV called for file: " + file.getAbsolutePath() +
                " with " + (newData != null ? newData.size() : 0) + " rows");

        if (file == null) {
            Log.e(TAG, "File parameter is null");
            return false;
        }

        if (newData == null || newData.isEmpty()) {
            Log.w(TAG, "No data provided to appendToCSV");
            return true; // Nothing to append is not an error
        }

        // Ensure directory exists
        File parentDir = file.getParentFile();
        if (parentDir != null && !parentDir.exists() && !parentDir.mkdirs()) {
            Log.e(TAG, "Failed to create directory: " + parentDir.getAbsolutePath());
            return false;
        }

        boolean fileExists = file.exists() && file.length() > 0;
        List<String> existingHeaders = new ArrayList<>();

        try (BufferedWriter writer = new BufferedWriter(new FileWriter(file, true))) {
            if (!fileExists) {
                // New file: Write headers from the first row of newData
                existingHeaders = new ArrayList<>(newData.get(0).keySet());
                writeEscapedLine(writer, existingHeaders);
                Log.d(TAG, "Creating new file with headers: " + existingHeaders);
            } else {
                // Existing file: Read the first line to get the header order
                existingHeaders = readHeader(file);
                Log.d(TAG, "Existing file headers: " + existingHeaders);

                // Validate data structure
                if (!validateDataStructure(existingHeaders, newData)) {
                    Log.e(TAG, "New data structure does not match existing CSV file");
                    return false;
                }
            }

            // Write data rows
            List<String> rowValues = new ArrayList<>(existingHeaders.size());
            int rowsAppended = 0;

            for (Map<String, String> rowMap : newData) {
                rowValues.clear();

                for (String header : existingHeaders) {
                    String value = rowMap.get(header);
                    rowValues.add(value != null ? value : "");
                }
                writeEscapedLine(writer, rowValues);
                rowsAppended++;
            }

            Log.i(TAG, "Successfully appended " + rowsAppended + " rows to " + file.getAbsolutePath());
            return true;

        } catch (IOException e) {
            Log.e(TAG, "Failed to append to CSV file: " + file.getAbsolutePath(), e);
            return false;
        } catch (Exception e) {
            Log.e(TAG, "Unexpected error appending to CSV: " + file.getAbsolutePath(), e);
            return false;
        }
    }

    // Reads the first line of the CSV file to get the headers
    private List<String> readHeader(File file) throws IOException {
        if (!file.exists()) {
            throw new IOException("File does not exist: " + file.getAbsolutePath());
        }

        if (file.length() == 0) {
            throw new IOException("File is empty: " + file.getAbsolutePath());
        }

        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            String firstLine = reader.readLine();
            if (firstLine != null && !firstLine.trim().isEmpty()) {
                return parseCSVLine(firstLine);
            }
            throw new IOException("File exists but has no header or is empty");
        }
    }

    // Validates that all maps in newData contain all the existing headers
    private boolean validateDataStructure(List<String> existingHeaders, List<Map<String, String>> newData) {
        if (newData.isEmpty()) {
            Log.w(TAG, "No data to validate");
            return true;
        }

        Set<String> newDataKeys = newData.get(0).keySet();

        // Check if new data contains all existing headers
        if (!newDataKeys.containsAll(existingHeaders)) {
            Set<String> missingHeaders = new HashSet<>(existingHeaders);
            missingHeaders.removeAll(newDataKeys);
            Log.e(TAG, "New data missing required headers: " + missingHeaders +
                    ". Expected: " + existingHeaders + ", Found: " + newDataKeys);
            return false;
        }

        // Check for extra headers (warning only)
        if (!existingHeaders.containsAll(newDataKeys)) {
            Set<String> extraHeaders = new HashSet<>(newDataKeys);
            extraHeaders.removeAll(existingHeaders);
            Log.w(TAG, "New data contains extra headers that will be ignored: " + extraHeaders);
        }

        // Validate all rows have consistent structure
        for (int i = 0; i < newData.size(); i++) {
            Map<String, String> row = newData.get(i);
            if (!row.keySet().containsAll(existingHeaders)) {
                Log.e(TAG, "Row " + i + " missing some headers. Expected: " + existingHeaders);
                return false;
            }
        }

        return true;
    }

    // Helper method to write a line with proper CSV escaping
    private void writeEscapedLine(BufferedWriter writer, List<String> values) throws IOException {
        if (values.isEmpty()) {
            writer.newLine();
            return;
        }

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            String value = values.get(i);
            if (value != null && (value.contains(",") || value.contains("\n") || value.contains("\""))) {
                sb.append('"').append(value.replace("\"", "\"\"")).append('"');
            } else {
                sb.append(value);
            }
        }
        writer.write(sb.toString());
        writer.newLine();
    }

    public List<Map<String, String>> readCSV(File file) {
        List<Map<String, String>> dataList = new ArrayList<>();

        if (file == null) {
            Log.e(TAG, "File parameter is null in readCSV");
            return dataList;
        }

        if (!file.exists()) {
            Log.w(TAG, "File does not exist: " + file.getAbsolutePath());
            return dataList;
        }

        if (file.length() == 0) {
            Log.w(TAG, "File is empty: " + file.getAbsolutePath());
            return dataList;
        }

        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            String line;
            List<String> columns = null;
            int lineNumber = 0;
            int validRows = 0;

            while ((line = reader.readLine()) != null) {
                lineNumber++;

                if (line.trim().isEmpty()) {
                    Log.d(TAG, "Skipping empty line " + lineNumber);
                    continue;
                }

                List<String> values = parseCSVLine(line);

                if (columns == null) {
                    // First line is header
                    columns = values;
                    if (columns == null || columns.isEmpty()) {
                        Log.e(TAG, "No valid column headers found in file");
                        return dataList;
                    }
                    Log.d(TAG, "CSV headers found: " + columns);
                } else {
                    if (values == null || values.isEmpty()) {
                        Log.w(TAG, "Skipping invalid row at line " + lineNumber);
                        continue;
                    }

                    Map<String, String> rowMap = new HashMap<>();
                    int maxIndex = Math.min(values.size(), columns.size());

                    for (int i = 0; i < maxIndex; i++) {
                        String columnName = columns.get(i);
                        String value = values.get(i);
                        rowMap.put(columnName, value);
                    }

                    // Log column count mismatch as warning
                    if (values.size() != columns.size()) {
                        Log.w(TAG, "Line " + lineNumber + ": Column count mismatch. Expected " +
                                columns.size() + ", found " + values.size());
                    }

                    dataList.add(rowMap);
                    validRows++;
                }
            }

            Log.i(TAG, "Successfully read " + validRows + " data rows from " + file.getAbsolutePath());

        } catch (IOException e) {
            Log.e(TAG, "Error reading CSV file: " + file.getAbsolutePath(), e);
        } catch (Exception e) {
            Log.e(TAG, "Unexpected error reading CSV: " + file.getAbsolutePath(), e);
        }

        return dataList;
    }

    // Enhanced CSV line parser that handles quoted values and escaped quotes
    private List<String> parseCSVLine(String line) {
        List<String> values = new ArrayList<>();
        StringBuilder currentValue = new StringBuilder();
        boolean inQuotes = false;

        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);

            if (c == '"') {
                if (inQuotes) {
                    // Check if this is an escaped quote (double quote)
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        currentValue.append('"');
                        i++; // Skip the next quote
                    } else {
                        inQuotes = false;
                    }
                } else {
                    inQuotes = true;
                }
            } else if (c == ',' && !inQuotes) {
                // End of field
                values.add(currentValue.toString().trim());
                currentValue = new StringBuilder();
            } else {
                currentValue.append(c);
            }
        }

        // Add the last field
        values.add(currentValue.toString().trim());

        return values;
    }

    // Helper method to create empty file
    private boolean createEmptyFile(File file) {
        try {
            if (file.createNewFile()) {
                Log.d(TAG, "Created empty file: " + file.getAbsolutePath());
                return true;
            } else {
                Log.w(TAG, "File already exists or cannot be created: " + file.getAbsolutePath());
                return true; // File exists is not necessarily an error
            }
        } catch (IOException e) {
            Log.e(TAG, "Failed to create empty file: " + file.getAbsolutePath(), e);
            return false;
        }
    }
}
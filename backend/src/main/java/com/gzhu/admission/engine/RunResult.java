package com.gzhu.admission.engine;

import lombok.Data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Data
public class RunResult {
    private Long runId;
    private int admittedCount;
    private int unadmittedCount;
    private Map<Long, String> admittedTo = new LinkedHashMap<>();
    private List<String> logs = new ArrayList<>();
}

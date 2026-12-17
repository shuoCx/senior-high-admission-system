package com.gzhu.admission.engine;

import com.gzhu.admission.dto.ChoiceDTO;
import com.gzhu.admission.dto.PlanDTO;
import com.gzhu.admission.dto.QualificationDTO;
import com.gzhu.admission.dto.StudentDTO;
import com.gzhu.admission.statewriter.StateWriter;
import lombok.Data;

import java.util.List;

@Data
public class RunContext {
    private Long runId;
    private List<StudentDTO> students;
    private List<PlanDTO> plans;
    private List<ChoiceDTO> choices;
    private List<QualificationDTO> qualifications;
    private StateWriter stateWriter;
    private Integer g1;
    private Integer delta;
    private Integer minLine;
}

package com.gzhu.admission.dto;

import lombok.Data;

import java.util.List;

/** 初中维度结果：考生录取情况 + 名额使用。 */
@Data
public class JuniorDetailDTO {

    /** 初中编号 */
    private String juniorId;

    /** 初中校名 */
    private String juniorName;

    /** 该初中考生录取情况 */
    private List<JuniorStudentDTO> students;

    /** 该初中名额使用 */
    private List<JuniorQuotaDTO> quotas;
}

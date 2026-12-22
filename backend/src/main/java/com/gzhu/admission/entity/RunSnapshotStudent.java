package com.gzhu.admission.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 运行结果快照（考生级）。
 *
 * <p>对应表 run_snapshot_student。每名考生一行，存的是**快照当时**的
 * 姓名、分数、同分序号、录取去向与未录取原因——不依赖当前基础表，
 * 因此重置重导基础数据后旧快照展示的仍然是旧一版数据。</p>
 */
@Data
@TableName("run_snapshot_student")
public class RunSnapshotStudent {

    /** 自增主键 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 所属快照 */
    private Long snapshotRunId;

    /** 考生编号（当时） */
    private Long studentId;

    /** 考生姓名（当时） */
    private String studentName;

    /** 中考总分（当时） */
    private Integer score;

    /** 同分序号（当时） */
    private Integer tieRank;

    /** 是否被录取 */
    private Integer admitted;

    /** 录取高中校名（当时） */
    private String schoolName;

    /** 录取批次 */
    private Integer batch;

    /** 录取所用志愿序号 */
    private Integer choiceOrder;

    /** 未录取原因（快照时即固定） */
    private String unadmittedReason;
}

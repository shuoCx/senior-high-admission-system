package com.gzhu.admission.controller;

import com.gzhu.admission.common.Result;
import com.gzhu.admission.dto.CompareResultDTO;
import com.gzhu.admission.dto.DemoResetResultDTO;
import com.gzhu.admission.dto.DemoSuiteImportRequest;
import com.gzhu.admission.dto.DemoSuiteImportResultDTO;
import com.gzhu.admission.dto.RunSnapshotDTO;
import com.gzhu.admission.exception.BizException;
import com.gzhu.admission.service.DemoDataResetService;
import com.gzhu.admission.service.DemoSuiteService;
import com.gzhu.admission.service.RunSnapshotService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 演示辅助接口：
 * <ul>
 *   <li>POST /api/demo/reset：清空演示库，供现场重新导入数据。</li>
 *   <li>GET  /api/demo/suite：演示数据包清单（套件 + 13 个文件的导入顺序）。</li>
 *   <li>POST /api/demo/suite/import：按顺序一键导入 13 个 xlsx（可选先重置、可选跑一次投档）。</li>
 *   <li>GET  /api/demo/run-snapshots：运行结果快照列表（对照实验页的快照下拉）。</li>
 *   <li>GET  /api/demo/compare-snapshots?snapshotA=&snapshotB=：两次快照的对照结果。</li>
 * </ul>
 *
 * <p>安全阀：
 * <ul>
 *   <li>{@code @Profile("!large")}：15 万规模库（dev,local,large）启动时本控制器不注册，
 *       请求会得到 404，从根本上杜绝误清大库。</li>
 *   <li>服务内部再校验一次数据库名必须是 admission_db。</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/demo")
@RequiredArgsConstructor
@Profile("!large")
public class DemoController {

    private final DemoDataResetService demoDataResetService;
    private final DemoSuiteService demoSuiteService;
    private final RunSnapshotService runSnapshotService;

    /** 清空演示库的全部基础数据与运行记录，并返回清空统计。 */
    @PostMapping("/reset")
    public Result<DemoResetResultDTO> reset() {
        return Result.ok(demoDataResetService.reset());
    }

    /** 演示数据包清单：套件、目录、13 个文件的导入顺序。 */
    @GetMapping("/suite")
    public Result<Map<String, Object>> suite() {
        Map<String, Object> data = new LinkedHashMap<>();
        try {
            Path dir = demoSuiteService.resolveDataDir();
            data.put("available", Boolean.TRUE);
            data.put("dir", dir.toString());
        } catch (BizException e) {
            data.put("available", Boolean.FALSE);
            data.put("dir", null);
            data.put("message", e.getMessage());
        }
        data.put("sets", demoSuiteService.availableSets());
        data.put("files", demoSuiteService.suiteFiles());
        return Result.ok(data);
    }

    /** 一键导入：可选先重置 → 按序导入 13 个文件 → 可选跑一次投档。 */
    @PostMapping("/suite/import")
    public Result<DemoSuiteImportResultDTO> importSuite(@RequestBody DemoSuiteImportRequest request) {
        return Result.ok(demoSuiteService.importSuite(request));
    }

    /** 运行结果快照列表（新的在前）：重置演示数据不会删除快照。 */
    @GetMapping("/run-snapshots")
    public Result<List<RunSnapshotDTO>> runSnapshots() {
        return Result.ok(runSnapshotService.list());
    }

    /**
     * 两次运行快照的对照（跨数据版本对照）。
     *
     * <p>与 {@code GET /api/runs/{idA}/compare/{idB}} 的差别：快照对照读的是
     * run_snapshot 系列表，不受「重置演示数据」影响，因此 A 套与 B 套
     * 两次运行可以放在同一个库里对照。</p>
     */
    @GetMapping("/compare-snapshots")
    public Result<CompareResultDTO> compareSnapshots(@RequestParam Long snapshotA,
                                                      @RequestParam Long snapshotB) {
        return Result.ok(runSnapshotService.compare(snapshotA, snapshotB));
    }
}

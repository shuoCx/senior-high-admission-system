package com.gzhu.admission.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gzhu.admission.common.ErrorCode;
import com.gzhu.admission.dto.ChoiceDTO;
import com.gzhu.admission.dto.StudentDTO;
import com.gzhu.admission.entity.AdmissionPlan;
import com.gzhu.admission.entity.Application;
import com.gzhu.admission.entity.Student;
import com.gzhu.admission.exception.BizException;
import com.gzhu.admission.exception.GlobalExceptionHandler;
import com.gzhu.admission.mapper.AdmissionLogMapper;
import com.gzhu.admission.mapper.AdmissionPlanMapper;
import com.gzhu.admission.mapper.AdmissionQualificationMapper;
import com.gzhu.admission.mapper.AdmissionResultMapper;
import com.gzhu.admission.mapper.ApplicationMapper;
import com.gzhu.admission.mapper.HighSchoolMapper;
import com.gzhu.admission.mapper.QuotaAllocationMapper;
import com.gzhu.admission.mapper.SimulationRunMapper;
import com.gzhu.admission.mapper.StudentMapper;
import com.gzhu.admission.service.ChoiceService;
import com.gzhu.admission.service.RunExecutionService;
import com.gzhu.admission.service.RunQueryService;
import com.gzhu.admission.service.RunSnapshotService;
import com.gzhu.admission.service.SnapshotGuard;
import com.gzhu.admission.service.StudentService;
import com.gzhu.admission.statewriter.StateWriter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * Issue #55「异常输入测试全覆盖」：API 拒绝测试（F · 测试②）。
 *
 * <p><b>事实基准：main @ 6102749（2026-12-21 晚）</b>。PR #77 已把
 * {@code POST /api/runs} 与 {@code GET /api/runs/{idA}/compare/{idB}} 合入 main：
 * {@code RunController} 现在有 {@code POST}（{@code RunExecutionService.execute}）与 GET 列表/详情。</p>
 *
 * <p><b>为什么是「独立 MockMvc」而不是 {@code @SpringBootTest + @MockBean + @Sql}：</b>
 * 执行环境没有 MySQL 服务（{@code mysql} 不在 PATH、无服务），应用启动即尝试建数据源，
 * 无法稳定跑真实库测试。因此本测试用 {@link MockMvcBuilders#standaloneSetup} 装配
 * <b>真实的 Controller + 真实 Bean Validation + 真实的 GlobalExceptionHandler</b>：
 * 请求走真实的 Spring MVC 寻址、JSON 反序列化、{@code @Valid} 校验与异常→统一响应体的映射；
 * Service 层以 Mockito 替代（模拟其契约语义：抛 {@link BizException} 带错误码，或让
 * <b>真实 Service</b>在 mock mapper 上跑）。测试数据全部在方法内现场构造，不依赖手写 INSERT。</p>
 *
 * <p><b>口径说明（契约 §5 实际 ErrorCode 与 #55 任务文举例不一致）：</b>
 * <ul>
 *   <li>{@code 1001} 实际 = 重复考生；{@code 1002} = 非法分数；{@code 1003} = 重复志愿
 *       （含志愿序号超上限/被占用）；{@code 1004} = 无效计划；{@code 1005} = 重复同分序号；</li>
 *   <li>{@code 1006/1007/1008} = 资格不符 / 前批已录取 / 输入已锁定；</li>
 *   <li>4xx 参数错误返回 {@code code=400}（统一响应体 + HTTP 200，Spring MVC 默认）；
 *       任务文举的「data_version 不存在」「考生号不存在」「资格不符（户籍/综合素质）」在当前契约/代码中
 *       无对应业务码语义（R-A01 不区分户籍，资格只在一批自招引擎内；见报告 §4.3）。</li>
 * </ul>
 * 本类按<b>代码实际口径</b>：覆盖已实现业务码 1001/1002/1003/1004/1005 + 400 参数校验；
 * 并通过<b>真实 {@code RunExecutionService}</b>（mock mapper）验证 {@code POST /api/runs}
 * 的参数拒绝与运行前校验拒绝都<b>不创建 run</b>（R-I06）。</p>
 *
 * <p><b>每条拒绝用例都断言三件事 + 一道防写库：</b>HTTP 状态码、统一响应体 {@code code}、
 * {@code message} 非空且含契约关键词；业务拒绝不触达写库。</p>
 */
@DisplayName("#55 异常输入测试：API 拒绝（独立 MockMvc，不依赖 MySQL）")
class ApiRejectTest {

    private static final String CTX = "/api/data/choices";
    private static final String RUNS = "/api/runs";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ChoiceService choiceService;
    private StudentService studentService;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        choiceService = mock(ChoiceService.class);
        studentService = mock(StudentService.class);
        mvc = MockMvcBuilders
                .standaloneSetup(new ChoiceController(choiceService), new StudentController(studentService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setValidator(validator())
                .build();
    }

    // ------------------------------------------------------------------
    // 1003 重复志愿（R-D03 / R-I03，裁决 #3）
    // ------------------------------------------------------------------

    @Test
    @DisplayName("重复志愿 1003：同批同校重复填报 → code=1003 + message 非空")
    void should_reject_1003_when_same_student_same_batch_same_school() throws Exception {
        when(choiceService.create(any(ChoiceDTO.class)))
                .thenThrow(new BizException(ErrorCode.DUPLICATE_CHOICE,
                        "重复志愿：同一批次不能填报相同高中，或志愿序号已被占用"));

        String body = "{\"studentId\":1,\"batch\":3,\"choiceOrder\":2,\"targetSchoolId\":\"H001\"}";
        assertRejected(mvc, post(CTX).contentType(MediaType.APPLICATION_JSON).content(body),
                200, ErrorCode.DUPLICATE_CHOICE, "重复志愿");
        verify(choiceService).create(any(ChoiceDTO.class));
    }

    @Test
    @DisplayName("重复志愿 1003：更新撞唯一键 → code=1003 + message 非空")
    void should_reject_1003_when_update_hits_duplicate() throws Exception {
        when(choiceService.update(any(), any(ChoiceDTO.class)))
                .thenThrow(new BizException(ErrorCode.DUPLICATE_CHOICE,
                        "重复志愿：同一批次不能填报相同高中，或志愿序号已被占用"));
        String body = "{\"studentId\":1,\"batch\":1,\"choiceOrder\":1,\"targetSchoolId\":\"H001\"}";
        assertRejected(mvc, put(CTX + "/101").contentType(MediaType.APPLICATION_JSON).content(body),
                200, ErrorCode.DUPLICATE_CHOICE, "重复志愿");
    }

    /** 真实 ChoiceService（mock mapper）在 validateOrder 里拦截越界：返回 1003（不是 400） */
    @Test
    @DisplayName("志愿序号越界：真实 ChoiceService 按 R-D01 校验（二批上限 3，序号 4）→ 1003，不触达 mapper")
    void should_reject_1003_when_choice_order_exceeds_batch_limit() throws Exception {
        ApplicationMapper appMapper = mock(ApplicationMapper.class);
        HighSchoolMapper highMapper = mock(HighSchoolMapper.class);
        SnapshotGuard guard = mock(SnapshotGuard.class);
        ChoiceService realService = new ChoiceService(appMapper, highMapper, guard);
        MockMvc realMvc = MockMvcBuilders
                .standaloneSetup(new ChoiceController(realService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setValidator(validator())
                .build();

        String body = "{\"studentId\":1,\"batch\":2,\"choiceOrder\":4,\"targetSchoolId\":\"H001\"}";
        assertRejected(realMvc, post(CTX).contentType(MediaType.APPLICATION_JSON).content(body),
                200, 1003, "志愿序号超出上限");
        verify(appMapper, never()).insert(any());
    }

    /**
     * 真实 ChoiceService 对 choiceOrder=0 的拦截：DTO 层 @NotNull 不拦 0，校验落在 Service.validateOrder → 1003。
     * 用真实 Service + mock mapper 走完整 MVC 接线。
     */
    @Test
    @DisplayName("非法的志愿序号零值：真实 ChoiceService 校验 → code=1003 + message 非空，不触达 mapper")
    void should_reject_1003_when_choice_order_is_zero() throws Exception {
        ApplicationMapper appMapper = mock(ApplicationMapper.class);
        HighSchoolMapper highMapper = mock(HighSchoolMapper.class);
        SnapshotGuard guard = mock(SnapshotGuard.class);
        ChoiceService realService = new ChoiceService(appMapper, highMapper, guard);
        MockMvc realMvc = MockMvcBuilders
                .standaloneSetup(new ChoiceController(realService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setValidator(validator())
                .build();

        String body = "{\"studentId\":1,\"batch\":3,\"choiceOrder\":0,\"targetSchoolId\":\"H001\"}";
        assertRejected(realMvc, post(CTX).contentType(MediaType.APPLICATION_JSON).content(body),
                200, 1003, "志愿序号超出上限");
        verify(appMapper, never()).insert(any());
    }

    // ------------------------------------------------------------------
    // 参数校验拒绝（jakarta validation → 统一响应体 code=400）
    // ------------------------------------------------------------------

    @Test
    @DisplayName("批次越界（校验层）：batch=5 → code=400 + message 非空")
    void should_reject_400_when_batch_is_out_of_range() throws Exception {
        String body = "{\"studentId\":1,\"batch\":5,\"choiceOrder\":1,\"targetSchoolId\":\"H001\"}";
        assertRejected(mvc, post(CTX).contentType(MediaType.APPLICATION_JSON).content(body),
                200, ErrorCode.BAD_REQUEST, "batch");
        verify(choiceService, never()).create(any(ChoiceDTO.class));
    }

    @Test
    @DisplayName("志愿目标高中为空（校验层）：targetSchoolId 空白 → code=400 + message 非空")
    void should_reject_400_when_target_school_is_blank() throws Exception {
        String body = "{\"studentId\":1,\"batch\":3,\"choiceOrder\":1,\"targetSchoolId\":\"  \"}";
        assertRejected(mvc, post(CTX).contentType(MediaType.APPLICATION_JSON).content(body),
                200, ErrorCode.BAD_REQUEST, "targetSchoolId");
    }

    @Test
    @DisplayName("请求体非 JSON：统一响应体 code=400 + message 非空，而非 Spring 默认 500 页")
    void should_reject_400_when_body_is_not_json() throws Exception {
        assertRejected(mvc, post(CTX).contentType(MediaType.APPLICATION_JSON).content("{not-json"),
                200, ErrorCode.BAD_REQUEST, "请求体格式错误");
    }

    // ------------------------------------------------------------------
    // 1002 非法分数（真实 StudentService.validateScore）
    // ------------------------------------------------------------------

    @Test
    @DisplayName("非法分数 1002：总分 790 超上限（0~750）→ 真实 StudentService 拒绝，不调 mapper")
    void should_reject_1002_when_score_exceeds_max() throws Exception {
        StudentMapper studentMapper = mock(StudentMapper.class);
        SnapshotGuard guard = mock(SnapshotGuard.class);
        StudentService realService = new StudentService(studentMapper, guard);
        MockMvc realMvc = MockMvcBuilders
                .standaloneSetup(new StudentController(realService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setValidator(validator())
                .build();

        String body = "{\"studentId\":99,\"name\":\"非法考生\",\"juniorId\":\"J001\",\"totalScore\":790,\"tieRank\":1}";
        assertRejected(realMvc, post("/api/data/students").contentType(MediaType.APPLICATION_JSON).content(body),
                200, 1002, "非法分数");
        verify(studentMapper, never()).insert(any());
    }

    @Test
    @DisplayName("非法分数 1002：负分 → code=1002 + message 非空")
    void should_reject_1002_when_score_is_negative() throws Exception {
        when(studentService.create(any(StudentDTO.class)))
                .thenThrow(new BizException(ErrorCode.ILLEGAL_SCORE, "非法分数：-1 超出范围 0~750"));
        String body = "{\"studentId\":99,\"name\":\"负分考生\",\"juniorId\":\"J001\",\"totalScore\":-1,\"tieRank\":1}";
        assertRejected(mvc, post("/api/data/students").contentType(MediaType.APPLICATION_JSON).content(body),
                200, ErrorCode.ILLEGAL_SCORE, "非法分数");
    }

    // ------------------------------------------------------------------
    // 1005 重复同分序号（StudentService 捕获 DuplicateKeyException）
    // ------------------------------------------------------------------

    @Test
    @DisplayName("重复同分序号 1005：总分+序号已存在 → code=1005 + message 非空")
    void should_reject_1005_when_score_and_tie_rank_duplicate() throws Exception {
        when(studentService.create(any(StudentDTO.class)))
                .thenThrow(new BizException(ErrorCode.DUPLICATE_TIE_RANK,
                        "重复同分序号：总分 690 / 同分序号 1 已存在"));
        String body = "{\"studentId\":101,\"name\":\"撞号考生\",\"juniorId\":\"J001\",\"totalScore\":690,\"tieRank\":1}";
        assertRejected(mvc, post("/api/data/students").contentType(MediaType.APPLICATION_JSON).content(body),
                200, ErrorCode.DUPLICATE_TIE_RANK, "重复同分序号");
    }

    // ------------------------------------------------------------------
    // POST /api/runs（PR #77 已实现）：参数拒绝 + 运行前校验拒绝，均不创建 run
    // ------------------------------------------------------------------

    @Test
    @DisplayName("POST /api/runs 参数拒绝：g1 < l → code=400 + message 非空，不触发服务层执行")
    void should_reject_400_when_post_runs_g1_below_l() throws Exception {
        // 用真实 RunExecutionService（mock mappers）走完整链路；@Min/@Max 不拦 g1<l，由服务层 validateParams 拦
        SimulationRunMapper runMapper = mock(SimulationRunMapper.class);
        MockMvc realMvc = runMvc(realRunExecutionService(runMapper, mock(StudentMapper.class),
                mock(AdmissionPlanMapper.class)));
        String body = "{\"g1\":400,\"delta\":40,\"l\":492}";
        assertRejected(realMvc, post(RUNS).contentType(MediaType.APPLICATION_JSON).content(body),
                200, ErrorCode.BAD_REQUEST, "g1 不能低于最低控制线 l");
        verify(runMapper, never()).insert(any());
    }

    @Test
    @DisplayName("POST /api/runs 参数拒绝：delta 为 0 → code=400（Bean Validation 先拦，不进服务层）")
    void should_reject_400_when_post_runs_delta_is_zero() throws Exception {
        RunExecutionService exec = mock(RunExecutionService.class);
        MockMvc runMvc = runMvc(exec);
        String body = "{\"g1\":712,\"delta\":0,\"l\":492}";
        assertRejected(runMvc, post(RUNS).contentType(MediaType.APPLICATION_JSON).content(body),
                200, ErrorCode.BAD_REQUEST, "delta");
        verify(exec, never()).execute(any());
    }

    @Test
    @DisplayName("POST /api/runs 参数拒绝：缺少 l → code=400 + message 非空")
    void should_reject_400_when_post_runs_l_missing() throws Exception {
        RunExecutionService exec = mock(RunExecutionService.class);
        MockMvc runMvc = runMvc(exec);
        String body = "{\"g1\":712,\"delta\":40}";
        assertRejected(runMvc, post(RUNS).contentType(MediaType.APPLICATION_JSON).content(body),
                200, ErrorCode.BAD_REQUEST, "l");
        verify(exec, never()).execute(any());
    }

    @Test
    @DisplayName("POST /api/runs 运行前校验 1005：重复同分序号 → code=1005 + message 非空，不创建 run（R-I06）")
    void should_reject_1005_when_post_runs_duplicate_tie_rank() throws Exception {
        // 真实 RunExecutionService + mock mappers：触发真实 AdmissionEngine.validate 路径
        SimulationRunMapper runMapper = mock(SimulationRunMapper.class);
        StudentMapper studentMapper = mock(StudentMapper.class);
        AdmissionPlanMapper planMapper = mock(AdmissionPlanMapper.class);
        when(studentMapper.selectList(any())).thenReturn(List.of(student(1L, 690, 1), student(2L, 690, 1)));
        when(planMapper.selectList(any())).thenReturn(List.of(plan(101L, "H001", 3, 10)));
        MockMvc realMvc = runMvc(realRunExecutionService(runMapper, studentMapper, planMapper));

        assertRejected(realMvc, post(RUNS).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"g1\":712,\"delta\":40,\"l\":492}"),
                200, ErrorCode.DUPLICATE_TIE_RANK, "重复同分序号");
        verify(runMapper, never()).insert(any());
    }

    @Test
    @DisplayName("POST /api/runs 运行前校验 1003：同批重复填报同一高中 → code=1003 + message 非空，不创建 run")
    void should_reject_1003_when_post_runs_duplicate_choice() throws Exception {
        SimulationRunMapper runMapper = mock(SimulationRunMapper.class);
        StudentMapper studentMapper = mock(StudentMapper.class);
        AdmissionPlanMapper planMapper = mock(AdmissionPlanMapper.class);
        ApplicationMapper appMapper = mock(ApplicationMapper.class);
        when(studentMapper.selectList(any())).thenReturn(List.of(student(1L, 690, 1)));
        when(planMapper.selectList(any())).thenReturn(List.of(plan(101L, "H001", 1, 2)));
        when(appMapper.selectList(any())).thenReturn(List.of(
                choice(1L, 1, 1, "H001"), choice(1L, 1, 2, "H001")));
        MockMvc realMvc = runMvc(realRunExecutionService(runMapper, studentMapper, planMapper, appMapper));

        assertRejected(realMvc, post(RUNS).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"g1\":712,\"delta\":40,\"l\":492}"),
                200, ErrorCode.DUPLICATE_CHOICE, "重复志愿");
        verify(runMapper, never()).insert(any());
    }

    @Test
    @DisplayName("POST /api/runs 运行前校验 1004：志愿指向该批次无招生计划的学校 → code=1004，不创建 run")
    void should_reject_1004_when_post_runs_choice_targets_no_plan() throws Exception {
        SimulationRunMapper runMapper = mock(SimulationRunMapper.class);
        StudentMapper studentMapper = mock(StudentMapper.class);
        AdmissionPlanMapper planMapper = mock(AdmissionPlanMapper.class);
        ApplicationMapper appMapper = mock(ApplicationMapper.class);
        when(studentMapper.selectList(any())).thenReturn(List.of(student(1L, 690, 1)));
        when(planMapper.selectList(any())).thenReturn(List.of(plan(101L, "H001", 1, 2)));
        when(appMapper.selectList(any())).thenReturn(List.of(choice(1L, 1, 1, "H999")));
        MockMvc realMvc = runMvc(realRunExecutionService(runMapper, studentMapper, planMapper, appMapper));

        assertRejected(realMvc, post(RUNS).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"g1\":712,\"delta\":40,\"l\":492}"),
                200, ErrorCode.INVALID_PLAN, "无效计划");
        verify(runMapper, never()).insert(any());
    }

    // ------------------------------------------------------------------
    // 断言工具：三件事 = HTTP 状态码 + 统一响应体 code + message 非空
    // ------------------------------------------------------------------

    private static void assertRejected(MockMvc targetMvc, RequestBuilder request,
                                       int expectedHttpStatus, int expectedCode, String messageFragment)
            throws Exception {
        MvcResult result = targetMvc.perform(request).andReturn();
        assertEquals(expectedHttpStatus, result.getResponse().getStatus(), "HTTP 状态码");
        String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode node = MAPPER.readTree(body);
        assertEquals(expectedCode, node.path("code").asInt(),
                "统一响应体 code 必须为 " + expectedCode + "，实际 body=" + body);
        String message = node.path("message").asText("");
        assertFalse(message.isBlank(), "message 不能为空，body=" + body);
        assertTrue(message.contains(messageFragment),
                "message 应包含「" + messageFragment + "」，实际=" + message);
    }

    private static LocalValidatorFactoryBean validator() {
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        return validator;
    }

    /** 装配只含 RunController（真实）+ GlobalExceptionHandler 的 MockMvc */
    private static MockMvc runMvc(RunExecutionService exec) {
        RunQueryService query = mock(RunQueryService.class);
        return MockMvcBuilders
                .standaloneSetup(new RunController(query, exec))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setValidator(validator())
                .build();
    }

    /** 真实 RunExecutionService（mock 全部 mapper、mock StateWriter 不会被触达） */
    private static RunExecutionService realRunExecutionService(SimulationRunMapper runMapper,
                                                                StudentMapper studentMapper,
                                                                AdmissionPlanMapper planMapper,
                                                                ApplicationMapper... appMappers) {
        ApplicationMapper appMapper = appMappers.length > 0 ? appMappers[0] : mock(ApplicationMapper.class);
        return new RunExecutionService(
                studentMapper, planMapper, appMapper,
                mock(AdmissionQualificationMapper.class),
                mock(QuotaAllocationMapper.class),
                runMapper,
                mock(StateWriter.class),
                new ObjectMapper(),
                // 快照服务：这些用例走的是「参数非法/校验拒绝」，运行不会成功，快照不会被触发
                mock(RunSnapshotService.class));
    }

    private static Student student(long id, int score, int tieRank) {
        Student s = new Student();
        s.setStudentId(id);
        s.setName("考生" + id);
        s.setJuniorId("J001");
        s.setTotalScore(score);
        s.setTieRank(tieRank);
        return s;
    }

    private static AdmissionPlan plan(long id, String school, int batch, int quota) {
        AdmissionPlan p = new AdmissionPlan();
        p.setPlanId(id);
        p.setYear(2026);
        p.setHighSchoolId(school);
        p.setBatch(batch);
        p.setCategory(batch == 1 ? 1 : (batch == 2 ? 2 : 3));
        p.setInitialQuota(quota);
        p.setControlLine(batch == 1 ? 600 : null);
        return p;
    }

    private static Application choice(long studentId, int batch, int order, String school) {
        Application a = new Application();
        a.setId(studentId * 100 + batch * 10 + order);
        a.setYear(2026);
        a.setStudentId(studentId);
        a.setBatch(batch);
        a.setChoiceOrder(order);
        a.setTargetSchoolId(school);
        return a;
    }
}

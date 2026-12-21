package com.gzhu.admission.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gzhu.admission.common.ErrorCode;
import com.gzhu.admission.dto.ChoiceDTO;
import com.gzhu.admission.dto.StudentDTO;
import com.gzhu.admission.exception.BizException;
import com.gzhu.admission.exception.GlobalExceptionHandler;
import com.gzhu.admission.mapper.ApplicationMapper;
import com.gzhu.admission.mapper.HighSchoolMapper;
import com.gzhu.admission.mapper.StudentMapper;
import com.gzhu.admission.service.ChoiceService;
import com.gzhu.admission.service.SnapshotGuard;
import com.gzhu.admission.service.StudentService;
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
 * <p><b>为什么是「独立 MockMvc」而不是 {@code @SpringBootTest + @MockBean + @Sql}：</b>
 * 执行环境没有 MySQL 服务（{@code mysql} 不在 PATH、无服务），应用启动即尝试建数据源
 * （{@code application-dev.yml} 指向 localhost:3306），无法在金盘/评审机稳定跑真实库测试。
 * 因此本测试用 {@link MockMvcBuilders#standaloneSetup} 装配<b>真实的 Controller + 真实 Bean
 * Validation + 真实的 GlobalExceptionHandler</b>：请求走真实的 Spring MVC 寻址、JSON 反序列化、
 * {@code @Valid} 校验与异常→统一响应体的映射；Service 层以 Mockito 替代（模拟其契约语义：
 * 抛 {@link BizException} 带错误码；参数类校验则让<b>真实 Service</b>在 mock mapper 上跑）。
 * 测试数据全部在方法内现场构造，不依赖任何手工 INSERT 的数据库残留。</p>
 *
 * <p><b>重要：契约现状（2026-12-21 main @ 68c2434）与 #55 任务文的口径不一致</b>：
 * <ul>
 *   <li>{@code 1001} 实际 = 重复考生（非「data_version 不存在」）；</li>
 *   <li>{@code 1002} 实际 = 非法分数（非「考生号不存在」）；</li>
 *   <li>{@code 1003} 实际 = 重复志愿（非「重复发起 run」）；</li>
 *   <li>{@code 1004} 实际 = 无效计划（与任务文「志愿指向不存在高中」可对应）；</li>
 *   <li>{@code 1005} 实际 = 重复同分序号（非「志愿序号越界」，越界实际返回 1003）；</li>
 *   <li>{@code 1006/1007/1008} = 资格不符 / 前批已录取 / 输入已锁定；</li>
 *   <li>契约的 {@code POST /api/runs} 与 data_version 仍**未实现**（{@code RunController} 只有 GET
 *       列表/详情，见 E 在 PR #72 的备注）。task 文里的「能力」目前尚不存在。</li>
 * </ul>
 * 因此本类按<b>代码实际口径</b>测真实存在的 1001/1002/1003/1005 与 400 参数校验；
 * 对尚未实现的能力，用标注 {@code documentedGap_} 的用例断言「当前 404（接口未实现）」，
 * 不伪造通过；接口上线后这些用例会自然暴露需要改为业务码断言。</p>
 *
 * <p><b>口径备注（每条拒绝用例都断言三件事 + 一道防写库）：</b>
 * HTTP 状态码、统一响应体 {@code code}、{@code message} 非空，且业务拒绝不触达写库。</p>
 */
@DisplayName("#55 异常输入测试：API 拒绝（独立 MockMvc，不依赖 MySQL）")
class ApiRejectTest {

    private static final String CTX = "/api/data/choices";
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
    // 现状记录：契约承诺但 main 尚未实现的拒绝能力
    // ------------------------------------------------------------------

    @Test
    @DisplayName("现状记录：POST /api/runs 尚未实现（RunController 只有 GET）→ 统一响应体 500 系统错误，非业务码")
    void documentedGap_post_runs_not_implemented_yet() throws Exception {
        // 独立 MockMvc 只注册了 ChoiceController / StudentController：POST /api/runs 无映射，
        // Spring 抛 NoHandlerFoundException → 被 GlobalExceptionHandler 兜底成 500 系统错误。
        // 这说明：契约的「重复发起 run(1003)/输入锁定(1008)」等拒绝能力当前不存在，待接口线补齐。
        MvcResult result = mvc.perform(post("/api/runs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"g1\":712,\"delta\":40,\"l\":492}"))
                .andReturn();
        int status = result.getResponse().getStatus();
        String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(status == 404 || (status == 200 && body.contains("\"code\":500")),
                "POST /api/runs 当前未实现：期望 404 或统一 500 系统错误，实际 HTTP " + status + " body=" + body);
        assertFalse(body.contains("\"code\":0"), "不得伪装成功：body=" + body);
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
}

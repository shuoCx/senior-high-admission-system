package com.gzhu.admission.controller;

import com.gzhu.admission.service.export.ExportService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class ExportControllerTest {

    @Test
    @DisplayName("导出接口把 runId 与 type 原样透传给 ExportService")
    void delegatesTypeAndRunId() throws IOException {
        ExportService exportService = mock(ExportService.class);
        ExportController controller = new ExportController(exportService);
        MockHttpServletResponse response = new MockHttpServletResponse();

        controller.export(7L, "stats", response);

        verify(exportService).export(7L, "stats", response);
    }

    @Test
    @DisplayName("导出接口 type 缺省时传 null，由 Service 默认按 results 处理")
    void passesNullTypeThrough() throws IOException {
        ExportService exportService = mock(ExportService.class);
        ExportController controller = new ExportController(exportService);
        MockHttpServletResponse response = new MockHttpServletResponse();

        controller.export(7L, null, response);

        verify(exportService).export(7L, null, response);
    }
}

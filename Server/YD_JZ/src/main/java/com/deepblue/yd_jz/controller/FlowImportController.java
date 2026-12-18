package com.deepblue.yd_jz.controller;

import com.deepblue.yd_jz.dto.BaseDto;
import com.deepblue.yd_jz.dto.FlowImportDto;
import com.deepblue.yd_jz.service.FlowImportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/flow-import")
@Tag(name = "账单导入与对账")
public class FlowImportController {

    @Autowired
    private FlowImportService flowImportService;

    @Operation(summary = "上传账单并预览，不写入流水")
    @PostMapping("/preview")
    public BaseDto<FlowImportDto.Preview> preview(@RequestParam("file") MultipartFile file) {
        if (file.isEmpty()) {
            return BaseDto.setErrorBean("账单文件为空", 40004);
        }
        String filename = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase();
        if (!filename.endsWith(".csv")) {
            return BaseDto.setErrorBean("第一阶段仅支持 CSV，请使用项目提供的测试样本", 40002);
        }
        if (file.getSize() > 5 * 1024 * 1024) {
            return BaseDto.setErrorBean("账单文件不能超过 5MB", 40004);
        }
        BaseDto<FlowImportDto.Preview> response = BaseDto.setSuccessBean();
        response.setData(flowImportService.preview(file));
        return response;
    }

    @Operation(summary = "确认导入账单")
    @PostMapping("/confirm")
    public BaseDto<FlowImportDto.ConfirmResult> confirm(@RequestBody FlowImportDto.ConfirmRequest request) throws Exception {
        BaseDto<FlowImportDto.ConfirmResult> response = BaseDto.setSuccessBean();
        response.setData(flowImportService.confirm(request));
        return response;
    }

    @Operation(summary = "查询最近导入批次")
    @GetMapping("/batches")
    public BaseDto<List<FlowImportDto.Batch>> batches() {
        BaseDto<List<FlowImportDto.Batch>> response = BaseDto.setSuccessBean();
        response.setData(flowImportService.listBatches());
        return response;
    }

    @Operation(summary = "回滚一个已确认导入批次")
    @PostMapping("/batches/{id}/rollback")
    public BaseDto<Integer> rollback(@PathVariable long id) throws Exception {
        BaseDto<Integer> response = BaseDto.setSuccessBean();
        response.setData(flowImportService.rollback(id));
        return response;
    }
}

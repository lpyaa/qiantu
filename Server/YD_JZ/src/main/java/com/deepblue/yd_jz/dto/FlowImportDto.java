package com.deepblue.yd_jz.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

public class FlowImportDto {

    @Data
    public static class Row {
        private int rowNo;
        private String externalTxnId;
        private String occurredAt;
        private String direction;
        private String money;
        private String merchant;
        private String category;
        private String accountName;
        private String note;
        private String fingerprint;
        private boolean duplicate;
        private boolean valid = true;
        private String error;
        private boolean selected = true;
        private Integer actionId;
        private Integer typeId;
        private Integer accountId;
    }

    @Data
    public static class Preview {
        private String sourceType;
        private String fileName;
        private String fileHash;
        private int totalCount;
        private int validCount;
        private int duplicateCount;
        private List<Row> rows = new ArrayList<>();
    }

    @Data
    public static class ConfirmRequest {
        private String sourceType;
        private String fileName;
        private String fileHash;
        private Integer expenseActionId;
        private Integer incomeActionId;
        private Integer expenseTypeId;
        private Integer incomeTypeId;
        private Integer accountId;
        private List<Row> rows = new ArrayList<>();
    }

    @Data
    public static class ConfirmResult {
        private long batchId;
        private int importedCount;
        private int duplicateCount;
        private int skippedCount;
    }

    @Data
    public static class Batch {
        private long id;
        private String sourceType;
        private String fileName;
        private String status;
        private int totalCount;
        private int importedCount;
        private int duplicateCount;
        private String createdAt;
        private String rolledBackAt;
    }
}

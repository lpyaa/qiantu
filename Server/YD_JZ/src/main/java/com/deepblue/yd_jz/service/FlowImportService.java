package com.deepblue.yd_jz.service;

import com.deepblue.yd_jz.dto.FlowAddRequestDto;
import com.deepblue.yd_jz.dto.FlowImportDto;
import com.deepblue.yd_jz.dto.AccountResponseDto;
import com.deepblue.yd_jz.exception.BusinessException;
import com.deepblue.yd_jz.exception.ErrorCode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class FlowImportService {

    private static final int MAX_ROWS = 2000;
    private static final DateTimeFormatter OUTPUT_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final List<DateTimeFormatter> INPUT_TIMES = List.of(
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
            DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm")
    );

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private FlowService flowService;

    @Autowired
    private AccountService accountService;

    public FlowImportDto.Preview preview(MultipartFile file) {
        try {
            byte[] bytes = file.getBytes();
            if (bytes.length == 0) throw new BusinessException(ErrorCode.FILE_VALIDATION_ERROR, "账单文件为空");
            String text = decode(bytes);
            List<List<String>> records = parseCsv(text);
            int headerIndex = findHeaderIndex(records);
            if (headerIndex < 0) {
                throw new BusinessException(ErrorCode.PARAM_FORMAT_ERROR, "无法识别表头，请使用支付宝、微信或银行卡 CSV 模板");
            }

            List<String> headers = records.get(headerIndex).stream().map(this::cleanHeader).toList();
            String sourceType = detectSource(headers);
            FlowImportDto.Preview preview = new FlowImportDto.Preview();
            preview.setSourceType(sourceType);
            preview.setFileName(file.getOriginalFilename() == null ? "statement.csv" : file.getOriginalFilename());
            preview.setFileHash(sha256(bytes));

            int dataRowNo = 0;
            for (int i = headerIndex + 1; i < records.size(); i++) {
                List<String> values = records.get(i);
                if (values.stream().allMatch(String::isBlank)) continue;
                if (++dataRowNo > MAX_ROWS) {
                    throw new BusinessException(ErrorCode.FILE_VALIDATION_ERROR, "单次最多导入 " + MAX_ROWS + " 条记录");
                }
                Map<String, String> record = zip(headers, values);
                FlowImportDto.Row row = parseRow(sourceType, record, dataRowNo);
                if (row.isValid()) {
                    boolean duplicate = existsFingerprint(row.getFingerprint());
                    row.setDuplicate(duplicate);
                    row.setSelected(!duplicate);
                } else {
                    row.setSelected(false);
                }
                preview.getRows().add(row);
            }
            preview.setTotalCount(preview.getRows().size());
            preview.setValidCount((int) preview.getRows().stream().filter(FlowImportDto.Row::isValid).count());
            preview.setDuplicateCount((int) preview.getRows().stream().filter(FlowImportDto.Row::isDuplicate).count());
            return preview;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.FILE_OPERATION_ERROR, "读取账单失败：" + e.getMessage());
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public FlowImportDto.ConfirmResult confirm(FlowImportDto.ConfirmRequest request) throws Exception {
        if (request.getRows() == null || request.getRows().isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_REQUIRED, "没有可导入的账单记录");
        }
        if (request.getExpenseActionId() == null || request.getIncomeActionId() == null
                || request.getExpenseTypeId() == null || request.getIncomeTypeId() == null) {
            throw new BusinessException(ErrorCode.PARAM_REQUIRED, "请先选择收入和支出的默认类型与分类");
        }

        KeyHolder holder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO flow_import_batch(source_type,file_name,file_hash,status,total_count,imported_count,duplicate_count,created_at) VALUES(?,?,?,?,?,?,?,NOW())",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, safe(request.getSourceType(), "GENERIC"));
            ps.setString(2, safe(request.getFileName(), "statement.csv"));
            ps.setString(3, safe(request.getFileHash(), ""));
            ps.setString(4, "COMMITTED");
            ps.setInt(5, request.getRows().size());
            ps.setInt(6, 0);
            ps.setInt(7, 0);
            return ps;
        }, holder);
        long batchId = holder.getKey().longValue();

        int imported = 0;
        int duplicates = 0;
        int skipped = 0;
        for (FlowImportDto.Row row : request.getRows()) {
            if (!row.isSelected() || !row.isValid()) {
                skipped++;
                continue;
            }
            if (existsFingerprint(row.getFingerprint())) {
                duplicates++;
                continue;
            }

            int actionId = row.getActionId() != null ? row.getActionId()
                    : ("INCOME".equals(row.getDirection()) ? request.getIncomeActionId() : request.getExpenseActionId());
            int typeId = row.getTypeId() != null ? row.getTypeId()
                    : ("INCOME".equals(row.getDirection()) ? request.getIncomeTypeId() : request.getExpenseTypeId());
            // 导入文件中的支付方式/账户名称优先映射到本地账户；页面选择的默认账户作为兜底。
            Integer accountId = row.getAccountId() != null ? row.getAccountId() : request.getAccountId();
            if (row.getAccountId() == null) {
                Integer matchedAccountId = resolveAccountId(row.getAccountName());
                if (matchedAccountId != null) accountId = matchedAccountId;
            }

            FlowAddRequestDto flow = new FlowAddRequestDto();
            flow.setMoney(row.getMoney());
            flow.setOccurredAt(row.getOccurredAt());
            flow.setfDate(row.getOccurredAt().substring(0, 10));
            flow.setActionId(actionId);
            flow.setTypeId(typeId);
            flow.setAccountId(accountId);
            flow.setCollect(false);
            flow.setFrom("import:" + safe(request.getSourceType(), "generic").toLowerCase(Locale.ROOT));
            String summary = buildSummary(row);
            flow.setNote(summary);
            int flowId = flowService.doAddFlow(flow);

            jdbcTemplate.update(
                    "INSERT INTO flow_import_item(batch_id,row_no,fingerprint,active_fingerprint,external_txn_id,flow_id,status,raw_summary) VALUES(?,?,?,?,?,?,?,?)",
                    batchId, row.getRowNo(), row.getFingerprint(), row.getFingerprint(), row.getExternalTxnId(), flowId, "IMPORTED", summary);
            imported++;
        }
        jdbcTemplate.update("UPDATE flow_import_batch SET imported_count=?, duplicate_count=? WHERE id=?", imported, duplicates, batchId);

        FlowImportDto.ConfirmResult result = new FlowImportDto.ConfirmResult();
        result.setBatchId(batchId);
        result.setImportedCount(imported);
        result.setDuplicateCount(duplicates);
        result.setSkippedCount(skipped);
        return result;
    }

    /**
     * 将第三方账单中的账户名称映射到本地账户。导入名称通常比本地名称更具体，
     * 因此采用“完全匹配 > 包含匹配 > 常见支付方式关键词”的确定性规则。
     */
    private Integer resolveAccountId(String importedName) {
        if (importedName == null || importedName.isBlank()) return null;
        String input = normalizeAccountName(importedName);
        if (input.isBlank()) return null;

        AccountResponseDto best = null;
        int bestScore = 0;
        for (AccountResponseDto account : accountService.getAllAccount()) {
            String local = normalizeAccountName(account.getName());
            if (local.isBlank()) continue;
            int score = 0;
            if (local.equals(input)) score = 100;
            else if (local.contains(input) || input.contains(local)) score = 80;
            else if (samePaymentAlias(input, local)) score = 60;
            if (score > bestScore) {
                best = account;
                bestScore = score;
            }
        }
        return best == null ? null : best.getId();
    }

    private String normalizeAccountName(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[\\s·\\-_/()（）]", "");
    }

    private boolean samePaymentAlias(String imported, String local) {
        String[] aliases = {"支付宝", "微信", "零钱", "银行卡", "银行", "信用卡", "借记卡"};
        for (String alias : aliases) {
            if (imported.contains(alias) && local.contains(alias)) return true;
        }
        return false;
    }

    @Transactional(rollbackFor = Exception.class)
    public int rollback(long batchId) throws Exception {
        String status = jdbcTemplate.query(
                "SELECT status FROM flow_import_batch WHERE id=?",
                rs -> rs.next() ? rs.getString(1) : null,
                batchId);
        if (status == null) throw new BusinessException(ErrorCode.FILE_NOT_FOUND, "导入批次不存在");
        if (!"COMMITTED".equals(status)) throw new BusinessException(ErrorCode.INVALID_STATE, "该批次已回滚或不可回滚");

        List<Integer> flowIds = jdbcTemplate.query(
                "SELECT flow_id FROM flow_import_item WHERE batch_id=? AND status='IMPORTED' AND flow_id IS NOT NULL ORDER BY id DESC",
                (rs, rowNum) -> rs.getInt(1), batchId);
        for (Integer flowId : flowIds) flowService.doDeleteFlow(flowId);
        jdbcTemplate.update("UPDATE flow_import_item SET status='ROLLED_BACK', active_fingerprint=NULL WHERE batch_id=?", batchId);
        jdbcTemplate.update("UPDATE flow_import_batch SET status='ROLLED_BACK', rolled_back_at=NOW() WHERE id=?", batchId);
        return flowIds.size();
    }

    public List<FlowImportDto.Batch> listBatches() {
        return jdbcTemplate.query(
                "SELECT id,source_type,file_name,status,total_count,imported_count,duplicate_count,created_at,rolled_back_at FROM flow_import_batch ORDER BY id DESC LIMIT 50",
                (rs, rowNum) -> {
                    FlowImportDto.Batch batch = new FlowImportDto.Batch();
                    batch.setId(rs.getLong("id"));
                    batch.setSourceType(rs.getString("source_type"));
                    batch.setFileName(rs.getString("file_name"));
                    batch.setStatus(rs.getString("status"));
                    batch.setTotalCount(rs.getInt("total_count"));
                    batch.setImportedCount(rs.getInt("imported_count"));
                    batch.setDuplicateCount(rs.getInt("duplicate_count"));
                    batch.setCreatedAt(String.valueOf(rs.getTimestamp("created_at")));
                    if (rs.getTimestamp("rolled_back_at") != null) batch.setRolledBackAt(String.valueOf(rs.getTimestamp("rolled_back_at")));
                    return batch;
                });
    }

    private FlowImportDto.Row parseRow(String source, Map<String, String> record, int rowNo) {
        FlowImportDto.Row row = new FlowImportDto.Row();
        row.setRowNo(rowNo);
        try {
            if ("ALIPAY".equals(source)) {
                row.setExternalTxnId(first(record, "交易号", "支付宝交易号", "商家订单号"));
                row.setOccurredAt(normalizeTime(first(record, "交易时间", "创建时间")));
                row.setDirection(parseDirection(first(record, "收/支", "收支"), null, null));
                row.setMoney(normalizeMoney(first(record, "金额", "金额（元）", "金额(元)")));
                row.setMerchant(first(record, "交易对方", "对方"));
                row.setCategory(first(record, "交易分类", "分类"));
                row.setAccountName(first(record, "收/付款方式", "支付方式"));
                row.setNote(first(record, "商品说明", "商品名称", "备注"));
            } else if ("WECHAT".equals(source)) {
                row.setExternalTxnId(first(record, "交易单号", "商户单号"));
                row.setOccurredAt(normalizeTime(first(record, "交易时间")));
                row.setDirection(parseDirection(first(record, "收/支", "收支"), null, null));
                row.setMoney(normalizeMoney(first(record, "金额(元)", "金额（元）", "金额")));
                row.setMerchant(first(record, "交易对方"));
                row.setCategory(first(record, "交易类型"));
                row.setAccountName(first(record, "支付方式"));
                row.setNote(first(record, "商品", "商品说明", "备注"));
            } else {
                String income = first(record, "收入金额", "收入");
                String expense = first(record, "支出金额", "支出");
                row.setExternalTxnId(first(record, "交易流水号", "流水号", "交易号"));
                String date = first(record, "交易日期", "日期");
                String time = first(record, "交易时间", "时间");
                row.setOccurredAt(normalizeTime((date + " " + time).trim()));
                row.setDirection(parseDirection(first(record, "收/支", "收支"), income, expense));
                row.setMoney(normalizeMoney("INCOME".equals(row.getDirection()) ? income : expense));
                row.setMerchant(first(record, "对方户名", "交易对方", "商户"));
                row.setCategory(first(record, "交易摘要", "摘要", "交易类型"));
                row.setAccountName(first(record, "账户", "卡号"));
                row.setNote(first(record, "交易摘要", "备注"));
            }
            row.setFingerprint(sha256((source + "|" + safe(row.getExternalTxnId(), "") + "|" + row.getOccurredAt()
                    + "|" + row.getDirection() + "|" + row.getMoney() + "|" + safe(row.getMerchant(), "")).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            row.setValid(false);
            row.setError(e.getMessage());
        }
        return row;
    }

    private String detectSource(List<String> headers) {
        if (headers.contains("收入金额") || headers.contains("支出金额")) return "BANK";
        if (headers.contains("交易单号") || headers.contains("商户单号")) return "WECHAT";
        if (headers.contains("交易号") || headers.contains("支付宝交易号")) return "ALIPAY";
        return "GENERIC";
    }

    private int findHeaderIndex(List<List<String>> records) {
        for (int i = 0; i < Math.min(records.size(), 30); i++) {
            String joined = String.join("|", records.get(i));
            if ((joined.contains("交易时间") || joined.contains("交易日期"))
                    && (joined.contains("金额") || joined.contains("收入") || joined.contains("支出"))) return i;
        }
        return -1;
    }

    private List<List<String>> parseCsv(String text) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"') {
                if (quoted && i + 1 < text.length() && text.charAt(i + 1) == '"') { cell.append('"'); i++; }
                else quoted = !quoted;
            } else if (c == ',' && !quoted) {
                row.add(cell.toString().trim()); cell.setLength(0);
            } else if ((c == '\n' || c == '\r') && !quoted) {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                row.add(cell.toString().trim()); cell.setLength(0);
                if (row.stream().anyMatch(v -> !v.isBlank())) rows.add(row);
                row = new ArrayList<>();
            } else cell.append(c);
        }
        row.add(cell.toString().trim());
        if (row.stream().anyMatch(v -> !v.isBlank())) rows.add(row);
        return rows;
    }

    private Map<String, String> zip(List<String> headers, List<String> values) {
        Map<String, String> result = new LinkedHashMap<>();
        for (int i = 0; i < headers.size(); i++) result.put(headers.get(i), i < values.size() ? values.get(i).trim() : "");
        return result;
    }

    private String decode(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            return Charset.forName("GB18030").decode(ByteBuffer.wrap(bytes)).toString();
        }
    }

    private String normalizeTime(String value) {
        String normalized = safe(value, "").trim();
        if (normalized.matches("\\d{4}[-/]\\d{2}[-/]\\d{2}")) normalized += " 12:00:00";
        for (DateTimeFormatter formatter : INPUT_TIMES) {
            try { return LocalDateTime.parse(normalized, formatter).format(OUTPUT_TIME); }
            catch (DateTimeParseException ignored) { }
        }
        throw new IllegalArgumentException("无法识别交易时间：" + value);
    }

    private String normalizeMoney(String value) {
        String clean = safe(value, "").replace("¥", "").replace("￥", "").replace(",", "").trim();
        if (clean.isBlank() || "-".equals(clean)) throw new IllegalArgumentException("金额为空");
        BigDecimal money = new BigDecimal(clean).abs().setScale(2, java.math.RoundingMode.HALF_UP);
        if (money.signum() <= 0) throw new IllegalArgumentException("金额必须大于 0");
        return money.toPlainString();
    }

    private String parseDirection(String value, String income, String expense) {
        String text = safe(value, "");
        if (!safe(income, "").isBlank() && !"-".equals(income.trim())) return "INCOME";
        if (!safe(expense, "").isBlank() && !"-".equals(expense.trim())) return "EXPENSE";
        return (text.contains("收入") || text.contains("收款") || text.contains("入账")) ? "INCOME" : "EXPENSE";
    }

    private boolean existsFingerprint(String fingerprint) {
        Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM flow_import_item WHERE active_fingerprint=?", Integer.class, fingerprint);
        return count != null && count > 0;
    }

    private String buildSummary(FlowImportDto.Row row) {
        String title = !safe(row.getNote(), "").isBlank() ? row.getNote() : row.getCategory();
        String merchant = safe(row.getMerchant(), "");
        return (merchant.isBlank() ? "" : merchant + " · ") + safe(title, "账单导入");
    }

    private String first(Map<String, String> record, String... keys) {
        for (String key : keys) {
            String value = record.get(cleanHeader(key));
            if (value != null && !value.isBlank()) return value.trim();
        }
        return "";
    }

    private String cleanHeader(String value) {
        return safe(value, "").replace("\uFEFF", "").trim();
    }

    private String safe(String value, String fallback) {
        return value == null ? fallback : value;
    }

    private String sha256(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (Exception e) { throw new IllegalStateException("SHA-256 不可用", e); }
    }
}

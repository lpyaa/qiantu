package com.deepblue.yd_jz.task;
import com.deepblue.yd_jz.service.*;
import com.deepblue.yd_jz.utils.CronBuilder;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;
import java.time.LocalDateTime;
@Component
public class AutoExcelExecuteTask {
    private final AccountJobs accounts;
    private final AutoExcelConfigService config;
    private final AutoExcelExecuteService execute;
    public AutoExcelExecuteTask(AccountJobs accounts, AutoExcelConfigService config, AutoExcelExecuteService execute) {
        this.accounts=accounts; this.config=config; this.execute=execute;
    }
    @Scheduled(cron="0 * * * * ?")
    public void scan() {
        accounts.forEach(() -> {
            if (!config.isEnabled()) return;
            var now = LocalDateTime.now().withSecond(0).withNano(0);
            var cron = CronExpression.parse(CronBuilder.build("monthly",config.getTime(),null,config.getDayOfMonth()));
            if (now.equals(cron.next(now.minusSeconds(1)))) execute.runOnce();
        });
    }
}

package com.deepblue.yd_jz.controller;

import com.deepblue.yd_jz.dto.BaseDto;
import com.deepblue.yd_jz.service.AccountHistoryService;
import com.deepblue.yd_jz.service.AccountHistoryService.*;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/planning")
public class AccountHistoryController {
    private final AccountHistoryService history;
    public AccountHistoryController(AccountHistoryService history){this.history=history;}
    private <T> BaseDto<T> ok(T value){BaseDto<T> r=BaseDto.setSuccessBean();r.setData(value);return r;}
    @PostMapping("/sync") public BaseDto<Result> sync(@RequestBody Patch patch)throws Exception{
        return ok(history.sync(patch));
    }
    @GetMapping("/snapshots") public BaseDto<List<Snapshot>> snapshots(@RequestParam(required=false) Integer id){
        return ok(history.snapshots(id));
    }
    @PutMapping("/snapshots") public BaseDto<Snapshot> capture(@RequestBody Snapshot snapshot)throws Exception{
        return ok(history.capture(snapshot));
    }
}

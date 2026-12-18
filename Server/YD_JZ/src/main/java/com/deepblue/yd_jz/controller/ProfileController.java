package com.deepblue.yd_jz.controller;

import com.deepblue.yd_jz.dto.BaseDto;
import com.deepblue.yd_jz.service.ProfileService;
import com.deepblue.yd_jz.service.ProfileService.Profile;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/profile")
public class ProfileController {
    private final ProfileService profiles;
    public ProfileController(ProfileService profiles) { this.profiles = profiles; }

    @PostMapping("/current")
    public BaseDto<Profile> current(@RequestHeader(value="X-Decision-Token", required=false) String legacy) {
        BaseDto<Profile> result = BaseDto.setSuccessBean();
        result.setData(profiles.current(legacy));
        return result;
    }

    @PutMapping("/current")
    public BaseDto<Profile> save(@RequestBody Profile profile) {
        BaseDto<Profile> result = BaseDto.setSuccessBean();
        result.setData(profiles.save(profile));
        return result;
    }
}

package com.goldenhour.casework;

import com.goldenhour.decide.DecisionRules;
import com.goldenhour.decide.ReleaseDecider;
import com.goldenhour.decide.TheftDecider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class WorkConfig {
    @Bean
    TheftDecider theftDecider(DecisionRules rules) {
        return new TheftDecider(rules);
    }

    @Bean
    ReleaseDecider releaseDecider(DecisionRules rules) {
        return new ReleaseDecider(rules);
    }
}

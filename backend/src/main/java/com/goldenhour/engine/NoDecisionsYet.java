package com.goldenhour.engine;

import java.util.List;
import org.springframework.stereotype.Component;

@Component
class NoDecisionsYet implements CaseEvaluator {
    @Override
    public List<Intent> evaluate(CaseRef ref) {
        return List.of();
    }
}

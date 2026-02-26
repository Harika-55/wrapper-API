package com.sabbpe.nttdata.controllers;

import com.sabbpe.nttdata.dtos.EasebuzzHashGenerateRequest;
import com.sabbpe.nttdata.services.ClientProfileService;
import com.sabbpe.nttdata.utils.HashUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/v1/easebuzz/hash")
@RequiredArgsConstructor
public class EasebuzzHashController {

    private final ClientProfileService clientProfileService;

    @PostMapping("/generate")
    public ResponseEntity<Map<String, Object>> generateCallbackHash(
            @RequestBody EasebuzzHashGenerateRequest request
    ) {
        String usedSalt = request.getSalt();

        if (isBlank(usedSalt)) {
            if (isBlank(request.getEmail()) || isBlank(request.getPhone())) {
                throw new IllegalArgumentException("salt is required, or provide email+phone to fetch salt from DB");
            }
            Map<String, Object> mapping = clientProfileService.getEasebuzzMappingByCustomer(
                    request.getEmail(),
                    request.getPhone()
            );
            if (mapping == null || mapping.isEmpty() || mapping.get("easebuzzSalt") == null) {
                throw new IllegalArgumentException("Unable to resolve easebuzzSalt from DB for provided email+phone");
            }
            usedSalt = String.valueOf(mapping.get("easebuzzSalt"));
        }

        String raw = String.join("|",
                nvl(usedSalt),
                nvl(request.getStatus()),
                nvl(request.getUdf10()),
                nvl(request.getUdf9()),
                nvl(request.getUdf8()),
                nvl(request.getUdf7()),
                nvl(request.getUdf6()),
                nvl(request.getUdf5()),
                nvl(request.getUdf4()),
                nvl(request.getUdf3()),
                nvl(request.getUdf2()),
                nvl(request.getUdf1()),
                nvl(request.getEmail()),
                nvl(request.getFirstname()),
                nvl(request.getProductinfo()),
                nvl(request.getAmount()),
                nvl(request.getTxnid()),
                nvl(request.getKey())
        );

        String hash = HashUtil.sha512Hex(raw);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("status", true);
        response.put("message", "Easebuzz callback hash generated");
        response.put("salt", usedSalt);
        response.put("raw", raw);
        response.put("hash", hash);

        log.info("Generated Easebuzz callback hash for txnid={} hash={}", request.getTxnid(), hash);
        return ResponseEntity.ok(response);
    }

    private static String nvl(String value) {
        return value == null ? "" : value;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}

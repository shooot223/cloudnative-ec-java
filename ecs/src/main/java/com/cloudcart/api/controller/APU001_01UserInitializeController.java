package com.cloudcart.api.controller;

import com.cloudcart.api.business.APU001_01UserInitializeBusiness;
import com.cloudcart.api.common.auth.COM001_02AuthenticatedActor;
import com.cloudcart.api.common.http.COM001_10ApiInput;
import com.cloudcart.api.common.http.COM001_10ParsedHttpInput;
import com.cloudcart.api.common.response.COM001_07ApiResponseFactory;
import com.cloudcart.api.common.response.COM001_07ApiResponseFactory.COM001_07ApiResponse;
import com.cloudcart.api.dto.request.APU001_01UserInitializeCommand;
import com.cloudcart.api.dto.response.APU001_01UserInitializeResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * 会員初期化と本人情報の取得を受け付ける。<br>
 * 共通受付で解決した会員主体と入力をBusinessに渡す。
 */
@RestController
public final class APU001_01UserInitializeController extends COM001_07BaseController {
    private final APU001_01UserInitializeBusiness business;

    APU001_01UserInitializeController(COM001_07ApiResponseFactory responses, HttpServletRequest request,
            APU001_01UserInitializeBusiness business) {
        super(responses, request);
        this.business = business;
    }

    /**
     * 会員情報を取得し、親Controllerから共通応答を返す。<br>
     * 例外は共通例外処理に委ねる。
     *
     * @param actor 認証済み会員
     * @param input JSONツリー方式の受付結果
     * @return 会員情報を含む正常応答
     */
    @PostMapping("/api/v1/users/initialize")
    public ResponseEntity<COM001_07ApiResponse<APU001_01UserInitializeResponse>> initialize(
            @RequestAttribute(COM001_02AuthenticatedActor.ATTRIBUTE) COM001_02AuthenticatedActor actor,
            @COM001_10ApiInput COM001_10ParsedHttpInput<JsonNode> input) {
        var command = new APU001_01UserInitializeCommand(actor.subject(), actor.accessToken(),
                input.bodyPresent(), input.body(), input.query());
        return success(business.initialize(command));
    }
}

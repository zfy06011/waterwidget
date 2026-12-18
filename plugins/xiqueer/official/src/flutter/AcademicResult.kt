package com.water.widget.flutter

import com.water.widget.plugin.xiqueer.model.ApiError
import com.water.widget.plugin.xiqueer.model.ApiResult

internal fun <T> ApiResult<T>.requireData(): T = when (this) {
    is ApiResult.Success -> data
    is ApiResult.Error -> throw BackendFailure(
        when (code) {
            ApiError.AUTH_EXPIRED -> "backend_session"
            ApiError.TIMEOUT -> "backend_timeout"
            ApiError.NETWORK_ERROR -> "backend_transport"
            ApiError.PARSE_ERROR -> "backend_response"
            ApiError.RATE_LIMITED -> "backend_rate_limit"
            ApiError.ACCESS_DENIED -> "backend_access"
            else -> "backend_operation"
        },
        message.ifBlank { "教务服务暂不可用" },
    )
}

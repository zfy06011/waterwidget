package com.water.widget.flutter

import com.water.widget.plugin.weilai.api.WeilaiError
import com.water.widget.plugin.weilai.api.WeilaiResult

internal fun <T> WeilaiResult<T>.requireData(): T = when (this) {
    is WeilaiResult.Ok -> value
    is WeilaiResult.Err -> throw BackendFailure(
        when (error) {
            is WeilaiError.AuthExpired -> "backend_session"
            is WeilaiError.Timeout -> "backend_timeout"
            is WeilaiError.Network -> "backend_transport"
            is WeilaiError.Parse -> "backend_response"
            else -> "backend_operation"
        },
        error.describe(),
    )
}

package ui.clickupservice.shared.web

import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.multipart.MaxUploadSizeExceededException
import ui.clickupservice.shared.exception.BusinessException
import java.io.IOException

@RestControllerAdvice
class ExceptionController {

    @ExceptionHandler(MaxUploadSizeExceededException::class)
    fun handleMaxUploadSizeExceeded(ex: MaxUploadSizeExceededException): ResponseEntity<MyErrorBody> {
        return ResponseEntity(
            MyErrorBody(413, "Upload too large. Maximum file size is 10 MB and maximum total request size is 12 MB."),
            HttpStatus.PAYLOAD_TOO_LARGE
        )
    }

    @ExceptionHandler(BusinessException::class)
    fun handleControllerException(request: HttpServletRequest, ex: Throwable): ResponseEntity<*> {

        return ResponseEntity(MyErrorBody(400, ex.message.toString()), HttpStatus.BAD_REQUEST)
    }

    @ExceptionHandler(IOException::class)
    fun handleIOException(request: HttpServletRequest, ex: Throwable): ResponseEntity<*> {

        return ResponseEntity(MyErrorBody(400, ex.message.toString()), HttpStatus.BAD_REQUEST)
    }

    data class MyErrorBody(val code: Int, val message: String)
}

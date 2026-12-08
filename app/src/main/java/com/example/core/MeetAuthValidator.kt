package com.example.core

enum class PasswordStrength(val label: String, val fraction: Float) {
    EMPTY("", 0f),
    WEAK("Weak", 0.33f),
    MEDIUM("Fair", 0.66f),
    STRONG("Strong", 1f)
}

/**
 * Pure-Kotlin input validation for Email/Password login, sign-up, and password reset.
 */
object MeetAuthValidator {
    private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

    fun validateEmail(raw: String): String? {
        val email = raw.trim()
        return when {
            email.isEmpty() -> "Email address is required."
            !EMAIL_REGEX.matches(email) -> "Enter a valid email address."
            else -> null
        }
    }

    fun validateFullName(raw: String): String? {
        val name = raw.trim()
        return when {
            name.length < 2 -> "Enter your full name (at least 2 characters)."
            name.length > 80 -> "Full name must be 80 characters or fewer."
            else -> null
        }
    }

    fun validatePassword(raw: String, isSignUp: Boolean): String? {
        return when {
            raw.isEmpty() -> "Password is required."
            raw.length < 6 -> "Password must be at least 6 characters."
            isSignUp && raw.any { it.isWhitespace() } -> "Password cannot contain spaces."
            else -> null
        }
    }

    fun validateConfirmPassword(password: String, confirm: String): String? {
        return when {
            confirm.isEmpty() -> "Please confirm your password."
            password != confirm -> "Passwords do not match."
            else -> null
        }
    }

    fun evaluatePasswordStrength(password: String): PasswordStrength {
        if (password.isEmpty()) return PasswordStrength.EMPTY
        var score = 0
        if (password.length >= 6) score++
        if (password.length >= 10) score++
        if (password.any { it.isUpperCase() } && password.any { it.isLowerCase() }) score++
        if (password.any { it.isDigit() }) score++
        if (password.any { !it.isLetterOrDigit() }) score++
        return when {
            password.length < 6 || score <= 2 -> PasswordStrength.WEAK
            score <= 3 -> PasswordStrength.MEDIUM
            else -> PasswordStrength.STRONG
        }
    }
}

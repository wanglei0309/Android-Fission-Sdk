// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT
package com.infineon.secora.wallet.utils.hostedui

import com.infineon.secora.wallet.client.data.models.capturecard.ColorConfig
import com.infineon.secora.wallet.client.data.models.capturecard.ErrorPromptConfig
import com.infineon.secora.wallet.client.data.models.capturecard.FieldValidationMessages
import com.infineon.secora.wallet.client.data.models.capturecard.InputFieldConfig
import com.infineon.secora.wallet.client.data.models.capturecard.ScreenConfiguration

/**
 * Description: HostedUILanguage.kt handles the responsibility of parsing language into respective ScreenConfiguration
 * which can be feed during setScreenConfiguration api.
 * This config is used in wallet sdk while displaying hosted ui
 **/
enum class HostedUILanguage {

    ENGLISH,
    FRENCH,
    GERMAN,
    DUTCH,
    SPANISH;

    /**
     * Returns the corresponding [ScreenConfiguration] based on the current enum type.
     *
     * The language only decides the texts; the colors are the same for every language and come from [colorConfig],
     * which the app builds with [HostedUIColorFactory]. English keeps the SDK's own texts, so only the colors are sent.
     *
     * @param colorConfig The hosted UI colors to send with the configuration.
     * @return The [ScreenConfiguration] for the selected language.
     */
    fun getScreenConfiguration(colorConfig: ColorConfig): ScreenConfiguration? {
        return when (this) {
            ENGLISH -> ScreenConfiguration(colorConfig = colorConfig)
            FRENCH -> getFrenchConfig(colorConfig)
            GERMAN -> getGermanConfig(colorConfig)
            DUTCH -> getDutchConfig(colorConfig)
            SPANISH -> getSpanishConfig(colorConfig)
        }
    }

    /**
     * Creates and returns the French-specific [ScreenConfiguration].
     *
     * This configuration includes:
     * - The hosted UI colors sent by the app (same for every language) for the French locale
     * - Localized input field labels and hints in French
     * - Error prompt messages translated to French
     *
     * @return A fully populated [ScreenConfiguration] configured for French users.
     */
    private fun getFrenchConfig(colorConfig: ColorConfig): ScreenConfiguration {
        val inputFieldConfig = InputFieldConfig(
            cardNumberText = "Numéro de carte",
            cardExpiryText = "Valide jusqu'à",
            cardExpiryHint = "MM/AA",
            addCardButtonText = "Ajouter une carte de paiement",
            cancelButtonText = "Annuler",
            cvvText = "CVV",
            cvvHint = "***",
            screenTitle = "Détails de la carte"
        )

        val fieldValidationMessages = FieldValidationMessages(
            cardNumberRequired = "Le numéro de carte est obligatoire.",
            expiryDateRequired = "La date d'expiration est obligatoire.",
            cvvRequired = "Le CVV est obligatoire.",
            invalidCvv = "Veuillez saisir un CVV valide à 3 chiffres.",
            invalidExpiry = "Saisir une date d'expiration valide.",
        )
        val errorPromptConfig = ErrorPromptConfig(
            promptLuhnCheckErrorMessage = "Veuillez entrer un numéro de carte valide",
            promptCardSupportedErrorMessage = "Nous acceptons uniquement MasterCard et Visa. Veuillez entrer une carte valide.",
            fieldValidationMessages = fieldValidationMessages
        )

        return ScreenConfiguration(
            colorConfig = colorConfig,
            inputFieldConfig = inputFieldConfig,
            errorPromptConfig = errorPromptConfig
        )
    }

    /**
     * Creates and returns the German-specific [ScreenConfiguration].
     *
     * This configuration includes:
     * - The hosted UI colors sent by the app (same for every language) for the German locale
     * - Localized input field labels and hints in German
     * - Error prompt messages translated to German
     *
     * @return A fully populated [ScreenConfiguration] configured for German users.
     */
    private fun getGermanConfig(colorConfig: ColorConfig): ScreenConfiguration {
        val inputFieldConfig = InputFieldConfig(
            cardNumberText = "Kartennummer",
            cardExpiryText = "Gültig bis",
            cardExpiryHint = "MM/JJ",
            addCardButtonText = "Zahlungskarte hinzufügen",
            cancelButtonText = "Abbrechen",
            cvvText = "CVV",
            cvvHint = "***",
            screenTitle = "Kartendetails"
        )

        val fieldValidationMessages = FieldValidationMessages(
            cardNumberRequired = "Kartennummer ist erforderlich.",
            expiryDateRequired = "Ablaufdatum ist erforderlich.",
            cvvRequired = "CVV ist erforderlich.",
            invalidCvv = "Bitte geben Sie einen gültigen 3-stelligen CVV ein.",
            invalidExpiry = "Gültiges Ablaufdatum eingeben.",
        )
        val errorPromptConfig = ErrorPromptConfig(
            promptLuhnCheckErrorMessage = "Bitte eine gültige Kartennummer eingeben.",
            promptCardSupportedErrorMessage = "Wir unterstützen nur MasterCard und Visa. Bitte eine gültige Karte eingeben.",
            fieldValidationMessages = fieldValidationMessages
        )

        return ScreenConfiguration(
            colorConfig = colorConfig,
            inputFieldConfig = inputFieldConfig,
            errorPromptConfig = errorPromptConfig
        )
    }

    /**
     * Creates and returns the Dutch-specific [ScreenConfiguration].
     *
     * This configuration includes:
     * - The hosted UI colors sent by the app (same for every language) for the Dutch locale
     * - Localized input field labels and hints in Dutch
     * - Error prompt messages translated to Dutch
     *
     * @return A fully populated [ScreenConfiguration] configured for Dutch users.
     */
    private fun getDutchConfig(colorConfig: ColorConfig): ScreenConfiguration {
        val inputFieldConfig = InputFieldConfig(
            cardNumberText = "Kaartnummer",
            cardExpiryText = "Geldig tot",
            cardExpiryHint = "MM/JJ",
            addCardButtonText = "Betaalkaart toevoegen",
            cancelButtonText = "Annuleren",
            cvvText = "CVV",
            cvvHint = "***",
            screenTitle = "Kaartgegevens"
        )
        val fieldValidationMessages = FieldValidationMessages(
            cardNumberRequired = "Kaartnummer is verplicht.",
            expiryDateRequired = "Vervaldatum is verplicht.",
            cvvRequired = "CVV is verplicht.",
            invalidCvv = "Voer een geldige CVV van 3 cijfers in.",
            invalidExpiry = "Voer een geldige vervaldatum in.",
        )
        val errorPromptConfig = ErrorPromptConfig(
            promptLuhnCheckErrorMessage = "Voer een geldig kaartnummer in.",
            promptCardSupportedErrorMessage = "We ondersteunen alleen MasterCard en Visa. Voer een geldige kaart in.",
            fieldValidationMessages = fieldValidationMessages
        )

        return ScreenConfiguration(
            colorConfig = colorConfig,
            inputFieldConfig = inputFieldConfig,
            errorPromptConfig = errorPromptConfig
        )
    }

    /**
     * Creates and returns the Spanish-specific [ScreenConfiguration].
     *
     * This configuration includes:
     * - The hosted UI colors sent by the app (same for every language) for the Spanish locale
     * - Localized input field labels and hints in Spanish
     * - Error prompt messages translated to Spanish
     *
     * @return A fully populated [ScreenConfiguration] configured for Spanish users.
     */
    private fun getSpanishConfig(colorConfig: ColorConfig): ScreenConfiguration {
        val inputFieldConfig = InputFieldConfig(
            cardNumberText = "Número de tarjeta",
            cardExpiryText = "Válida hasta",
            cardExpiryHint = "MM/AA",
            addCardButtonText = "Añadir tarjeta de pago",
            cancelButtonText = "Cancelar",
            cvvText = "CVV",
            cvvHint = "***",
            screenTitle = "Datos de la tarjeta"
        )

        val fieldValidationMessages = FieldValidationMessages(
            cardNumberRequired = "El número de tarjeta es obligatorio.",
            expiryDateRequired = "La fecha de caducidad es obligatoria.",
            cvvRequired = "El CVV es obligatorio.",
            invalidCvv = "Introduce un CVV válido de 3 dígitos.",
            invalidExpiry = "Introduce una fecha de caducidad válida.",
        )
        val errorPromptConfig = ErrorPromptConfig(
            promptLuhnCheckErrorMessage = "Introduce un número de tarjeta válido.",
            promptCardSupportedErrorMessage = "Solo admitimos MasterCard y Visa. Introduce una tarjeta válida.",
            fieldValidationMessages = fieldValidationMessages
        )

        return ScreenConfiguration(
            colorConfig = colorConfig,
            inputFieldConfig = inputFieldConfig,
            errorPromptConfig = errorPromptConfig
        )
    }
}
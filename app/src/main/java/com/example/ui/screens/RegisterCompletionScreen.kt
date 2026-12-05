package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.AuthUiState
import com.example.ui.components.RawErrorBanner
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalMuseExtendedColors
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RegisterCompletionScreen(
  uiState: AuthUiState,
  onFirstNameChange: (String) -> Unit,
  onLastNameChange: (String) -> Unit,
  onDobChange: (String) -> Unit,
  onSubmit: () -> Unit,
  onBackToEmail: () -> Unit,
  onDismissError: () -> Unit,
  onOpenInspector: () -> Unit,
  onOpenWebAuth: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  BackHandler(enabled = !uiState.isLoading) {
    onBackToEmail()
  }

  val extendedColors = LocalMuseExtendedColors.current
  var showDatePickerDialog by remember { mutableStateOf(false) }

  val currentCal = Calendar.getInstance()
  val currentYear = currentCal.get(Calendar.YEAR)

  // Configure Material 3 Date Picker: restricted to 18+ years to prevent registration blocks
  val datePickerState =
    rememberDatePickerState(
      initialSelectedDateMillis = 946684800000L, // 2000-01-01 UTC
      selectableDates =
        object : SelectableDates {
          override fun isSelectableDate(utcTimeMillis: Long): Boolean {
            val eighteenYearsAgo = System.currentTimeMillis() - (18L * 365L + 5L) * 24L * 3600L * 1000L
            return utcTimeMillis <= eighteenYearsAgo
          }

          override fun isSelectableYear(year: Int): Boolean {
            return year in 1920..(currentYear - 18)
          }
        },
    )

  if (showDatePickerDialog) {
    DatePickerDialog(
      onDismissRequest = { showDatePickerDialog = false },
      confirmButton = {
        TextButton(
          onClick = {
            datePickerState.selectedDateMillis?.let { utcMillis ->
              val sdf =
                SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                  timeZone = TimeZone.getTimeZone("UTC")
                }
              onDobChange(sdf.format(Date(utcMillis)))
            }
            showDatePickerDialog = false
          },
          modifier = Modifier.testTag("confirm_date_picker_button"),
        ) {
          Text("ঠিক আছে (OK)")
        }
      },
      dismissButton = {
        TextButton(onClick = { showDatePickerDialog = false }) {
          Text("বাতিল (Cancel)")
        }
      },
    ) {
      DatePicker(
        state = datePickerState,
        title = {
          Text(
            text = "জন্মতারিখ নির্বাচন করুন (১৮+ বছর)",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(start = 24.dp, top = 16.dp),
          )
        },
      )
    }
  }

  // Calculate age from current dateOfBirth
  val computedAge = remember(uiState.dateOfBirth) {
    val raw = uiState.dateOfBirth.trim()
    val parts = raw.split("-")
    if (parts.size == 3) {
      val birthYear = parts[0].toIntOrNull()
      val birthMonth = parts[1].toIntOrNull()
      val birthDay = parts[2].toIntOrNull()
      if (birthYear != null && birthMonth != null && birthDay != null) {
        val today = Calendar.getInstance()
        var age = today.get(Calendar.YEAR) - birthYear
        val thisMonth = today.get(Calendar.MONTH) + 1
        val thisDay = today.get(Calendar.DAY_OF_MONTH)
        if (thisMonth < birthMonth || (thisMonth == birthMonth && thisDay < birthDay)) {
          age--
        }
        age
      } else null
    } else null
  }

  val isUnderage = computedAge != null && computedAge < 18
  val isEligibleAdult = computedAge != null && computedAge >= 18

  Column(
    modifier =
      modifier
        .fillMaxSize()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 20.dp, vertical = 16.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().widthIn(max = 560.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      // Step Header Status
      Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, extendedColors.httpSuccess.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.PersonAdd,
              contentDescription = null,
              tint = extendedColors.httpSuccess,
              modifier = Modifier.size(18.dp),
            )
            Text(
              text = "Sign-Up Required • registration_state=completion_required",
              style = MaterialTheme.typography.labelMedium,
              color = extendedColors.httpSuccess,
            )
          }
          Text(
            text = "Contact: ${uiState.maskedContact ?: uiState.email} • flow=register",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = JetBrainsMonoFontFamily,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(20.dp),
          verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
          Text(
            text = stringResource(R.string.register_screen_heading),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = "নতুন একাউন্ট তৈরির জন্য নাম ও জন্মতারিখ দিন। Meta ও Muse-এর নিয়ম অনুযায়ী বয়স কমপক্ষে ১৮ বছর হতে হবে।",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )

          // First Name & Last Name (Always displayed for transparency and zero-empty submissions)
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            OutlinedTextField(
              value = uiState.firstName,
              onValueChange = onFirstNameChange,
              label = { Text(stringResource(R.string.first_name_label)) },
              placeholder = { Text("Alex") },
              leadingIcon = { Icon(Icons.Rounded.Badge, contentDescription = null) },
              singleLine = true,
              enabled = !uiState.isLoading,
              keyboardOptions =
                KeyboardOptions(
                  capitalization = KeyboardCapitalization.Words,
                  imeAction = ImeAction.Next,
                ),
              shape = MaterialTheme.shapes.medium,
              modifier = Modifier.weight(1f).testTag("first_name_input"),
            )
            OutlinedTextField(
              value = uiState.lastName,
              onValueChange = onLastNameChange,
              label = { Text(stringResource(R.string.last_name_label)) },
              placeholder = { Text("Taylor") },
              singleLine = true,
              enabled = !uiState.isLoading,
              keyboardOptions =
                KeyboardOptions(
                  capitalization = KeyboardCapitalization.Words,
                  imeAction = ImeAction.Next,
                ),
              shape = MaterialTheme.shapes.medium,
              modifier = Modifier.weight(1f).testTag("last_name_input"),
            )
          }

          // Date of Birth Section with Calendar Picker
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
              value = uiState.dateOfBirth,
              onValueChange = onDobChange,
              label = { Text("জন্মতারিখ (Date of birth - YYYY-MM-DD)") },
              placeholder = { Text("2000-01-01", fontFamily = JetBrainsMonoFontFamily) },
              leadingIcon = {
                Icon(
                  imageVector = Icons.Rounded.CalendarMonth,
                  contentDescription = "Calendar",
                  tint = MaterialTheme.colorScheme.primary,
                )
              },
              trailingIcon = {
                IconButton(
                  onClick = { showDatePickerDialog = true },
                  modifier = Modifier.testTag("open_date_picker_button"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.DateRange,
                    contentDescription = "Select date from calendar",
                    tint = MaterialTheme.colorScheme.primary,
                  )
                }
              },
              singleLine = true,
              enabled = !uiState.isLoading,
              keyboardOptions =
                KeyboardOptions(
                  keyboardType = KeyboardType.Ascii,
                  imeAction = ImeAction.Done,
                ),
              keyboardActions = KeyboardActions(onDone = { onSubmit() }),
              shape = MaterialTheme.shapes.medium,
              modifier =
                Modifier
                  .fillMaxWidth()
                  .testTag("dob_input"),
            )

            // Button to open DatePicker
            OutlinedButton(
              onClick = { showDatePickerDialog = true },
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.fillMaxWidth().testTag("pick_dob_button"),
            ) {
              Icon(imageVector = Icons.Rounded.DateRange, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(8.dp))
              Text("📅 ক্যালেন্ডার থেকে তারিখ সিলেক্ট করুন (Pick Date)")
            }

            // Quick Preset Chips
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = "দ্রুত সিলেক্ট:",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              listOf(
                "2000-01-01" to "2000 (২৬ বছর)",
                "1998-05-15" to "1998 (২৮ বছর)",
                "2002-10-10" to "2002 (২৪ বছর)",
                "1995-04-12" to "1995 (৩১ বছর)",
              ).forEach { (presetVal, label) ->
                FilterChip(
                  selected = uiState.dateOfBirth == presetVal,
                  onClick = { onDobChange(presetVal) },
                  label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                  modifier = Modifier.testTag("preset_dob_$presetVal"),
                )
              }
            }

            // Age Eligibility Indicator
            if (isEligibleAdult) {
              Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                  )
                  Text(
                    text = "বয়স: $computedAge বছর • Meta/Muse রেজিস্ট্রেশনের জন্য উপযুক্ত (18+ Eligible)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                  )
                }
              }
            } else if (isUnderage) {
              Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(16.dp),
                  )
                  Text(
                    text = "বয়স: $computedAge বছর • Meta-তে ১৮ বছরের কম হলে রেজিস্ট্রেশন ব্লক করে!",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                  )
                }
              }
            }
          }

          val tosClause = uiState.pendingTos?.clause?.joinToString("") { it.text }.orEmpty()
          if (tosClause.isNotBlank()) {
            Surface(
              shape = MaterialTheme.shapes.small,
              color = MaterialTheme.colorScheme.surfaceContainer,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                Text(
                  text = tosClause,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                uiState.pendingTos?.contentVersion?.let { ver ->
                  Text(
                    text = "tos_content_version: $ver",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = MaterialTheme.colorScheme.primary,
                  )
                }
              }
            }
          }

          // Submit Button
          Button(
            onClick = onSubmit,
            enabled = !uiState.isLoading && !isUnderage,
            shape = MaterialTheme.shapes.medium,
            contentPadding = PaddingValues(vertical = 15.dp),
            modifier = Modifier.fillMaxWidth().testTag("complete_signup_button"),
          ) {
            if (uiState.isLoading) {
              CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary,
              )
              Spacer(Modifier.width(10.dp))
              Text(uiState.loadingLabel ?: "Completing sign-up…")
            } else {
              Text(
                text = stringResource(R.string.btn_complete_signup),
                fontWeight = FontWeight.SemiBold,
              )
            }
          }

          OutlinedButton(
            onClick = onOpenWebAuth,
            enabled = !uiState.isLoading,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().testTag("register_open_web_auth_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Language,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text("ব্রাউজার (WebView) দিয়ে সাইন-আপ করুন")
          }

          TextButton(
            onClick = onBackToEmail,
            enabled = !uiState.isLoading,
            modifier = Modifier.testTag("change_email_button"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
              contentDescription = stringResource(R.string.cd_back),
              modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.btn_change_email))
          }
        }
      }

      RawErrorBanner(
        error = uiState.activeError,
        onDismiss = onDismissError,
        onOpenInspector = onOpenInspector,
        onOpenWebAuth = onOpenWebAuth,
      )

      Spacer(modifier = Modifier.height(12.dp))
    }
  }
}

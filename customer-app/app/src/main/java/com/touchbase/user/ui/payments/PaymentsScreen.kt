package com.touchbase.user.ui.payments

import com.touchbase.user.ui.components.SectionHeader
import com.touchbase.user.ui.components.PaymentListItem
import com.touchbase.user.ui.components.LoadingState
import com.touchbase.user.ui.components.HeroCardShape
import com.touchbase.user.ui.components.EmptyState
import com.touchbase.user.ui.components.ButtonText
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.touchbase.user.data.model.LoanAccount
import com.touchbase.user.data.model.PaymentEntry
import com.touchbase.user.data.model.formatCentsAsCurrency
import com.touchbase.user.data.repository.DeviceRepository
import com.touchbase.user.ui.theme.Charcoal
import com.touchbase.user.ui.theme.CharcoalElevated
import com.touchbase.user.ui.theme.Emerald
import com.touchbase.user.ui.theme.TextPrimary
import com.touchbase.user.ui.theme.TextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaymentsScreen(
    repository: DeviceRepository,
    onBack: () -> Unit,
    onPayNow: () -> Unit
) {
    val account by repository.account.collectAsState()
    val payments by repository.payments.collectAsState()

    LaunchedEffect(Unit) {
        repository.refreshPayments()
    }

    Scaffold(
        containerColor = Charcoal,
        topBar = {
            TopAppBar(
                title = { Text("Payment History", fontWeight = FontWeight.Bold, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Charcoal,
                    titleContentColor = TextPrimary
                )
            )
        }
    ) { innerPadding ->
        if (payments.isEmpty() && account == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                LoadingState(message = "Loading your payments…")
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                account?.let {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        shape = HeroCardShape,
                        colors = CardDefaults.cardColors(containerColor = CharcoalElevated)
                    ) {
                        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "Remaining balance",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary
                            )
                            Text(
                                formatCentsAsCurrency(it.remainingBalanceCents, it.currencyCode),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(8.dp))
                            Button(
                                onClick = onPayNow,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Emerald,
                                    contentColor = Color(0xFF07130F)
                                )
                            ) {
                                Icon(Icons.Filled.AccountBalanceWallet, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                ButtonText("Pay with Mobile Money", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                if (payments.isEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    EmptyState(
                        icon = Icons.Filled.Receipt,
                        title = "No payments yet",
                        message = "Your payments will appear here as soon as they are confirmed."
                    )
                } else {
                    SectionHeader(
                        title = "Recent payments",
                        trailing = "${payments.size} ${if (payments.size == 1) "payment" else "payments"}",
                        modifier = Modifier.padding(top = 8.dp)
                    )
                    payments.forEach { payment ->
                        PaymentCard(payment, account)
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun PaymentCard(payment: PaymentEntry, account: LoanAccount?) {
    val currencyCode = account?.currencyCode ?: "GHS"
    PaymentListItem(
        method = payment.method,
        amountText = formatCentsAsCurrency(payment.amount, currencyCode),
        epochMillis = payment.createdAt,
        reference = payment.reference.orEmpty(),
        amountColor = Emerald,
        containerColor = CharcoalElevated
    )
}

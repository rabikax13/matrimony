package com.rabi.matrimony.service;

import java.math.BigDecimal;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

public final class BillingDocuments {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd MMM uuuu, HH:mm z")
            .withZone(ZoneId.of("Asia/Kolkata"));

    private BillingDocuments() {}

    public static String invoice(BillingService.Order order, boolean credit) {
        String title = credit ? "Sample GST credit note" : "Sample GST invoice";
        String invoiceNumber = number(order, false);
        String invoiceReference = credit ? "<p>Original invoice " + invoiceNumber + "</p>" : "";
        int sign = credit ? -1 : 1;
        String taxes = order.igstPaise() > 0 ? taxLine("IGST (18%)", sign * order.igstPaise())
                : taxLine("CGST (9%)", sign * order.cgstPaise()) + taxLine("SGST (9%)", sign * order.sgstPaise());
        return """
                <!doctype html>
                <html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width">
                <title>%s</title>
                <style>
                body{font:16px system-ui,sans-serif;color:#20252b;max-width:47rem;margin:3rem auto;padding:0 1rem}
                table{border-collapse:collapse;width:100%%}th,td{padding:.65rem;border-bottom:1px solid #ccc;text-align:left}
                td:last-child,th:last-child{text-align:right}.notice{padding:1rem;background:#fff3cd}
                </style>
                <h1>%s</h1>
                <p class="notice">TEST MODE · Sample only · No tax collected</p>
                <p>Document %s · %s</p>
                %s
                <p>Supplier · Matrimony test merchant, Tamil Nadu (33)</p>
                <p>Recipient · Test member</p>
                <p>Place of supply · %s</p>
                <table>
                  <thead><tr><th scope="col">Description</th><th scope="col">Amount (INR)</th></tr></thead>
                  <tbody>
                    %s
                    %s
                    <tr><th scope="row">%s</th><td><strong>%s</strong></td></tr>
                  </tbody>
                </table>
                </html>
                """.formatted(title, title, number(order, credit), DATE.format(credit ? order.refundedAt() : order.paidAt()),
                invoiceReference, order.placeOfSupply().label(), taxLine("Matrimony Plus · 30-day access", sign * order.subtotalPaise()),
                taxes, credit ? "Total credit" : "Total", money(sign * order.totalPaise()));
    }

    public static String number(BillingService.Order order, boolean credit) {
        return (credit ? "TCN-" : "TINV-") + order.id();
    }

    private static String taxLine(String description, int paise) {
        return "<tr><th scope=\"row\">" + description + "</th><td>" + money(paise) + "</td></tr>";
    }

    private static String money(int paise) {
        return "₹" + BigDecimal.valueOf(paise, 2).toPlainString();
    }
}

package com.narsing.banking;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Service
public class BankingNotificationService {
    private static final Logger log = LoggerFactory.getLogger(BankingNotificationService.class);
    private final ObjectProvider<JavaMailSender> mailSenders;
    public BankingNotificationService(ObjectProvider<JavaMailSender> mailSenders) {
        this.mailSenders = mailSenders;
    }

    public boolean sendOtp(String to, String customerName, String purpose, String otp) {
        JavaMailSender sender = mailSenders.getIfAvailable();
        if (sender == null || to == null || to.isBlank()) return false;
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setTo(to);
            message.setSubject("OTP for " + purpose + " - Universal Banking");
            message.setText("Dear " + customerName + ",\n\nYour OTP for " + purpose + " is " + otp
                + ". It is valid for 5 minutes. Do not share this OTP with anyone.\n\nUniversal Banking");
            sender.send(message);
            return true;
        } catch (RuntimeException ex) {
            // Notification failure must not disclose the OTP or undo the stored challenge.
            return false;
        }
    }
    public boolean sendAccountCreatedNotice(String to, String customerName, String accountNumber, String bankName) {
        JavaMailSender sender = mailSenders.getIfAvailable();
        if (sender == null || to == null || to.isBlank()) return false;
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setTo(to);
            message.setSubject("Your bank account has been created - Universal Banking");
            message.setText("Dear " + customerName + ",\n\n"
                + "Your bank account has been created successfully.\n\n"
                + "Bank: " + bankName + "\n"
                + "Account Number: " + accountNumber + "\n"
                + "Account Status: ACTIVE\n\n"
                + "Please keep your account details confidential. Never share your OTP, PIN or CVV with anyone.\n\n"
                + "Thank you for choosing Universal Banking.");
            sender.send(message);
            return true;
        } catch (RuntimeException ex) {
            // Email failure must not undo successful account creation.
            return false;
        }
    }

    public boolean sendTransactionNotice(String to, String customerName, String transactionType, java.math.BigDecimal amount, java.math.BigDecimal balance, String accountNumber, String transactionId) {
        JavaMailSender sender = mailSenders.getIfAvailable();
        if (sender == null || to == null || to.isBlank()) return false;
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setTo(to);
            String type = transactionType == null ? "BANKING" : transactionType.replace('_', ' ');
            message.setSubject(type + " successful - Universal Banking");
            message.setText("Dear " + customerName + ",\n\nYour " + type.toLowerCase()
                + " transaction was completed successfully.\n\nAccount: " + accountNumber
                + "\nTransaction ID: " + transactionId + "\nAmount: INR " + amount
                + "\nAvailable balance: INR " + balance
                + "\n\nNever share your OTP, PIN or CVV.\n\nUniversal Banking Customer Care");
            sender.send(message);
            return true;
        } catch (RuntimeException ex) {
            // Notification errors must not reverse a committed banking transaction.
            return false;
        }
    }
}

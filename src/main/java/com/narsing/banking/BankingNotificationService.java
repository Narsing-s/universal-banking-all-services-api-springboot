package com.narsing.banking;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Service
public class BankingNotificationService {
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
}

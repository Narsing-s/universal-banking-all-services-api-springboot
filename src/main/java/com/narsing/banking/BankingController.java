package com.narsing.banking;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping
public class BankingController {
    private final BankingService service;
    public BankingController(BankingService service){this.service=service;}

    @GetMapping("/health") public Map<String,Object> health(){return Map.of("status","UP","message","Universal Banking API is running","service","universal-banking-api","version","1.0.0","timestamp",java.time.Instant.now().toString());}

    @PostMapping("/auth/otp/generate") public Map<String,Object> generateOtp(@RequestBody Map<String,Object>b){return service.generateOtp(b);}
    @PostMapping("/auth/otp/verify") public Map<String,Object> verifyOtp(@RequestBody Map<String,Object>b){return service.verifyOtp(b);}

    @PostMapping("/accounts") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> createAccount(@RequestParam String aadhaarNumber,@RequestParam String bankName,@RequestBody Map<String,Object>b){return service.createAccount(b,aadhaarNumber,bankName);}
    @GetMapping("/accounts") public List<Map<String,Object>> accounts(@RequestParam(required=false)String status){return service.accounts(status);}
    @GetMapping("/accounts/{accountNumber}") public Map<String,Object> account(@PathVariable String accountNumber){return service.getAccount(accountNumber);}
    @PatchMapping("/accounts/{accountNumber}") public Map<String,Object> updateAccount(@PathVariable String accountNumber,@RequestBody Map<String,Object>b){return service.updateAccount(accountNumber,b);}
    @DeleteMapping("/accounts/{accountNumber}") public Map<String,Object> deleteAccount(@PathVariable String accountNumber){return service.deleteAccount(accountNumber);}
    @PostMapping("/accounts/{accountNumber}/deposit") public Map<String,Object> deposit(@PathVariable String accountNumber,@RequestBody Map<String,Object>b){return service.movement(accountNumber,b,true);}
    @PostMapping("/accounts/{accountNumber}/withdraw") public Map<String,Object> withdraw(@PathVariable String accountNumber,@RequestBody Map<String,Object>b){return service.movement(accountNumber,b,false);}
    @GetMapping("/accounts/{accountNumber}/transactions") public List<Map<String,Object>> transactions(@PathVariable String accountNumber){return service.transactions(accountNumber);}

    @PostMapping("/payments/{mode:upi|imps|neft|rtgs}") public Map<String,Object> transfer(@PathVariable String mode,@RequestBody Map<String,Object>b){return service.transfer(mode.toUpperCase(Locale.ROOT),b);}
    @PostMapping("/money-transfer") public Map<String,Object> moneyTransfer(@RequestBody Map<String,Object>b){Map<String,Object> result=service.transfer("MONEY",b);service.createRecord("MONEY_TRANSFER",result,String.valueOf(b.get("fromAccount")));return result;}
    @GetMapping("/money-transfer") public List<Map<String,Object>> moneyTransfers(@RequestParam String accountNumber){return service.records("MONEY_TRANSFER",accountNumber);}

    @PostMapping("/cards") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> createCard(@RequestBody Map<String,Object>b){return service.createRecord("CARD",b,String.valueOf(b.get("accountNumber")));}
    @GetMapping("/cards") public List<Map<String,Object>> cards(@RequestParam String accountNumber){return service.records("CARD",accountNumber);}
    @PostMapping("/loans") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> applyLoan(@RequestBody Map<String,Object>b){return service.createRecord("LOAN",b,String.valueOf(b.get("accountNumber")));}
    @GetMapping("/loans") public List<Map<String,Object>> loans(@RequestParam String accountNumber){return service.records("LOAN",accountNumber);}
    @GetMapping("/loans/{applicationId}") public Map<String,Object> loan(@PathVariable String applicationId){return service.record("LOAN",applicationId);}
    @PostMapping("/fixed-deposits") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> fixedDeposit(@RequestBody Map<String,Object>b){return service.createRecord("FIXED_DEPOSIT",b,String.valueOf(b.get("accountNumber")));}
    @GetMapping("/fixed-deposits") public List<Map<String,Object>> fixedDeposits(@RequestParam String accountNumber){return service.records("FIXED_DEPOSIT",accountNumber);}
    @PostMapping("/recurring-deposits") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> recurringDeposit(@RequestBody Map<String,Object>b){return service.createRecord("RECURRING_DEPOSIT",b,String.valueOf(b.get("accountNumber")));}
    @GetMapping("/recurring-deposits") public List<Map<String,Object>> recurringDeposits(@RequestParam String accountNumber){return service.records("RECURRING_DEPOSIT",accountNumber);}
    @PostMapping("/beneficiaries") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> addBeneficiary(@RequestBody Map<String,Object>b){return service.createRecord("BENEFICIARY",b,String.valueOf(b.get("accountNumber")));}
    @GetMapping("/beneficiaries") public List<Map<String,Object>> beneficiaries(@RequestParam String accountNumber){return service.records("BENEFICIARY",accountNumber);}
    @GetMapping("/beneficiaries/{id}") public Map<String,Object> beneficiary(@PathVariable String id){return service.record("BENEFICIARY",id);}
    @DeleteMapping("/beneficiaries/{id}") public Map<String,Object> deleteBeneficiary(@PathVariable String id){return service.deleteRecord("BENEFICIARY",id);}
    @PostMapping("/salary") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> salary(@RequestBody Map<String,Object>b){return service.createRecord("SALARY",b,String.valueOf(b.get("accountNumber")));}
    @GetMapping("/salary") public List<Map<String,Object>> salaries(@RequestParam String accountNumber){return service.records("SALARY",accountNumber);}
    @GetMapping("/salary/{salaryId}") public Map<String,Object> salaryById(@PathVariable String salaryId){return service.record("SALARY",salaryId);}

    @PostMapping("/assistance/whatsapp") public Map<String,Object> whatsapp(@RequestBody Map<String,Object>b){return Map.of("status","NOT_CONFIGURED","message","Configure a server-side WhatsApp provider adapter; no provider token is accepted from the client.");}
}
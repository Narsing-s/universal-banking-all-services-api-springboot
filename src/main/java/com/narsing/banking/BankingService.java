package com.narsing.banking;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.*;

@Service
public class BankingService {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final BankingNotificationService notifications;
    private final SecureRandom random = new SecureRandom();
    private static final Set<String> TYPES = Set.of("CARD","LOAN","FIXED_DEPOSIT","RECURRING_DEPOSIT","BENEFICIARY","MONEY_TRANSFER","SALARY");
    public BankingService(JdbcTemplate db, ObjectMapper json, BankingNotificationService notifications) { this.db = db; this.json = json; this.notifications = notifications; }

    private String encode(Object value) {
        try { return json.writeValueAsString(value); }
        catch (JsonProcessingException e) { throw new IllegalArgumentException("Invalid JSON data"); }
    }
    private Map<String,Object> map(String value) {
        try { return json.readValue(value, Map.class); }
        catch (Exception e) { return Map.of(); }
    }
    private BigDecimal amount(Map<String,Object> body) {
        try { BigDecimal a = new BigDecimal(String.valueOf(body.get("amount"))); if (a.signum() <= 0) throw new Exception(); return a; }
        catch (Exception e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "amount must be greater than zero"); }
    }
    private Map<String,Object> account(String number) {
        return db.query("SELECT account_number, full_name, date_of_birth, mobile_number, email, address, bank_name, status, balance, created_at FROM bank_accounts WHERE account_number=?",
          rs -> rs.next() ? Map.of("accountNumber",rs.getString("account_number"),"FullName",rs.getString("full_name"),
          "mobileNumber",rs.getString("mobile_number"),"email",rs.getString("email"),"bankName",rs.getString("bank_name"),
          "status",rs.getString("status"),"balance",rs.getBigDecimal("balance"),"address",Objects.toString(rs.getString("address"),""),
          "createdAt",rs.getTimestamp("created_at").toInstant().toString()) : null, number);
    }
    public List<Map<String,Object>> accounts(String status) {
        String sql="SELECT account_number,full_name,mobile_number,email,bank_name,status,balance FROM bank_accounts "+(status==null?"":"WHERE status=?")+" ORDER BY created_at DESC";
        return status==null ? db.query(sql,(rs,i)->Map.of("accountNumber",rs.getString(1),"FullName",rs.getString(2),"mobileNumber",rs.getString(3),"email",rs.getString(4),"bankName",rs.getString(5),"status",rs.getString(6),"balance",rs.getBigDecimal(7)))
          : db.query(sql,(rs,i)->Map.of("accountNumber",rs.getString(1),"FullName",rs.getString(2),"mobileNumber",rs.getString(3),"email",rs.getString(4),"bankName",rs.getString(5),"status",rs.getString(6),"balance",rs.getBigDecimal(7)),status);
    }
    public Map<String,Object> getAccount(String number) {
        Map<String,Object> result=account(number); if(result==null) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Account not found"); return result;
    }
    public Map<String,Object> createAccount(Map<String,Object> body,String aadhaar,String bank) {
        if(aadhaar==null||!aadhaar.matches("\\d{12}")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"aadhaarNumber must contain 12 digits");
        for(String field:List.of("FullName","dateOfBirth","mobileNumber","email")) if(body.get(field)==null||body.get(field).toString().isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,field+" is required");
        String mobile=String.valueOf(body.get("mobileNumber")).trim();
        String email=String.valueOf(body.get("email")).trim();
        if(!mobile.matches("\\d{10}")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"mobileNumber must contain 10 digits");
        if(!email.matches("^[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+$"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"email must be a valid email address");
        body.put("mobileNumber",mobile);
        body.put("email",email);
        String aadhaarHash;
        try{byte[] digest=java.security.MessageDigest.getInstance("SHA-256").digest(aadhaar.getBytes(java.nio.charset.StandardCharsets.UTF_8));aadhaarHash=java.util.HexFormat.of().formatHex(digest);}catch(Exception e){throw new IllegalStateException(e);}
        Integer aadhaarDuplicate=db.queryForObject("SELECT count(*) FROM bank_accounts WHERE aadhaar_hash=?",Integer.class,aadhaarHash);
        if(aadhaarDuplicate!=null&&aadhaarDuplicate>0)
            throw new ResponseStatusException(HttpStatus.CONFLICT,"This Aadhaar number is already registered.");
        Integer emailDuplicate=db.queryForObject("SELECT count(*) FROM bank_accounts WHERE lower(trim(email))=lower(?)",Integer.class,email);
        if(emailDuplicate!=null&&emailDuplicate>0)
            throw new ResponseStatusException(HttpStatus.CONFLICT,"This email address is already registered.");
        Integer mobileDuplicate=db.queryForObject("SELECT count(*) FROM bank_accounts WHERE trim(mobile_number)=?",Integer.class,mobile);
        if(mobileDuplicate!=null&&mobileDuplicate>0)
            throw new ResponseStatusException(HttpStatus.CONFLICT,"This mobile number is already registered.");
        String number=String.format("%012d",random.nextLong(1_000_000_000_000L));
        try {
          db.update("INSERT INTO bank_accounts(account_number,full_name,date_of_birth,mobile_number,email,address,bank_name,aadhaar_hash) VALUES (?,?,?,?,?,?,?,?)",
            number,body.get("FullName"),LocalDate.parse(body.get("dateOfBirth").toString()),body.get("mobileNumber"),body.get("email"),body.get("address"),bank,aadhaarHash);
        } catch(DuplicateKeyException e) {
          throw new ResponseStatusException(HttpStatus.CONFLICT,
              "Aadhaar, email, mobile number, or generated account number conflicts with an existing record. Check the customer details and retry.");
        }
        String customerName=Objects.toString(body.get("FullName"),"Customer");
        String customerEmail=Objects.toString(body.get("email"),"");
        boolean emailSent=notifications.sendAccountCreatedNotice(customerEmail,customerName,number,bank);
        return Map.of("message","Account created successfully","accountNumber",number,
            "emailStatus",emailSent?"SENT":"NOT_SENT");
    }
    public Map<String,Object> updateAccount(String n,Map<String,Object> b) {
        getAccount(n);
        db.update("UPDATE bank_accounts SET full_name=COALESCE(?,full_name),mobile_number=COALESCE(?,mobile_number),email=COALESCE(?,email),address=COALESCE(?,address),updated_at=now() WHERE account_number=?",b.get("FullName"),b.get("mobileNumber"),b.get("email"),b.get("address"),n);
        return Map.of("message","Account updated successfully");
    }
    public Map<String,Object> deleteAccount(String n) {
        getAccount(n);
        Integer count=db.queryForObject("SELECT count(*) FROM bank_transactions WHERE account_number=?",Integer.class,n);
        if(count!=null&&count>0) throw new ResponseStatusException(HttpStatus.CONFLICT,"Account with transaction history cannot be deleted; mark it inactive instead");
        db.update("DELETE FROM bank_accounts WHERE account_number=?",n); return Map.of("message","Account deleted successfully");
    }
    @Transactional
    public Map<String,Object> movement(String n,Map<String,Object> body,boolean deposit) {
        BigDecimal a=amount(body);
        List<BigDecimal> rows=db.query("SELECT balance FROM bank_accounts WHERE account_number=? AND status='ACTIVE' FOR UPDATE",(rs,i)->rs.getBigDecimal(1),n);
        if(rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Active account not found");
        BigDecimal current=rows.get(0), next=deposit?current.add(a):current.subtract(a);
        if(next.signum()<0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Insufficient balance");
        db.update("UPDATE bank_accounts SET balance=?,updated_at=now() WHERE account_number=?",next,n);
        String type=deposit?"DEPOSIT":"WITHDRAWAL";
        UUID id=UUID.randomUUID();
        db.update("INSERT INTO bank_transactions(transaction_id,account_number,transaction_type,amount,balance_after,remarks) VALUES (?,?,?,?,?,?)",id,n,type,a,next,body.get("remarks"));
        Map<String,Object> customer=getAccount(n);
        notifications.sendTransactionNotice(Objects.toString(customer.get("email"),""),Objects.toString(customer.get("FullName"),"Customer"),type,a,next,n,id.toString());
        return Map.of("accountNumber",n,"transactionId",id.toString(),"type",type,"amount",a,"balance",next,"timestamp",java.time.Instant.now().toString());
    }
    public List<Map<String,Object>> transactions(String n) {
        getAccount(n);
        return db.query("SELECT transaction_id,account_number,transaction_type,amount,balance_after,remarks,created_at FROM bank_transactions WHERE account_number=? ORDER BY created_at DESC",
          (rs,i)->Map.of("transactionId",rs.getObject(1).toString(),"accountNumber",rs.getString(2),"type",rs.getString(3),"amount",rs.getBigDecimal(4),"balance",rs.getBigDecimal(5),"remarks",Objects.toString(rs.getString(6),""),"timestamp",rs.getTimestamp(7).toInstant().toString()),n);
    }
    @Transactional
    public Map<String,Object> createRecord(String type,Map<String,Object> request,String account) {
        if(!TYPES.contains(type)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Unsupported resource type");
        if(account==null||account.isBlank()||"null".equals(account)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"accountNumber is required");
        getAccount(account);
        Map<String,Object> body=new LinkedHashMap<>(request);
        String status=type.equals("LOAN")?"UNDER_REVIEW":type.equals("CARD")?"PENDING":type.equals("SALARY")?"CREDITED":"ACTIVE";

        if(type.equals("BENEFICIARY")) {
            String target=String.valueOf(body.getOrDefault("beneficiaryAccount",""));
            String ifsc=String.valueOf(body.getOrDefault("ifscCode","")).toUpperCase(Locale.ROOT);
            if(target.isBlank()||target.equals(account)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"A different beneficiary account is required");
            if(!ifsc.matches("^[A-Z]{4}0[A-Z0-9]{6}$")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid IFSC code");
            Integer duplicate=db.queryForObject("SELECT count(*) FROM banking_records WHERE record_type='BENEFICIARY' AND account_number=? AND data->>'beneficiaryAccount'=? AND status<>'DELETED'",Integer.class,account,target);
            if(duplicate!=null&&duplicate>0) throw new ResponseStatusException(HttpStatus.CONFLICT,"Beneficiary already exists");
            body.put("ifscCode",ifsc);
        }
        if(type.equals("CARD")) {
            String cardType=String.valueOf(body.getOrDefault("cardType","")).toUpperCase(Locale.ROOT);
            String network=String.valueOf(body.getOrDefault("network","")).toUpperCase(Locale.ROOT);
            if(!Set.of("DEBIT","CREDIT").contains(cardType)||!Set.of("VISA","MASTERCARD","RUPAY").contains(network))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid card type or network");
            body.put("cardType",cardType);body.put("network",network);
            body.put("maskedCardNumber","XXXX XXXX XXXX "+String.format("%04d",random.nextInt(10000)));
        }
        if(type.equals("LOAN")) {
            BigDecimal principal;
            try{principal=new BigDecimal(String.valueOf(body.get("loanAmount")));}catch(Exception e){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"loanAmount is required");}
            int months;
            try{months=Integer.parseInt(String.valueOf(body.getOrDefault("tenure",0)));}catch(Exception e){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"tenure must be a number of months");}
            String loanType=String.valueOf(body.getOrDefault("loanType","")).toUpperCase(Locale.ROOT);
            Map<String,BigDecimal> rates=Map.of("PERSONAL",new BigDecimal("12.5"),"HOME",new BigDecimal("8.5"),"VEHICLE",new BigDecimal("9.25"),"EDUCATION",new BigDecimal("7.5"),"GOLD",new BigDecimal("10.0"),"BUSINESS",new BigDecimal("13.5"));
            if(principal.signum()<=0||months<1||months>360||!rates.containsKey(loanType))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid loan amount, supported loanType or tenure");
            List<BigDecimal> salaries=db.query("SELECT (data->>'monthlySalary')::numeric FROM banking_records WHERE record_type='SALARY' AND account_number=? AND status='CREDITED' ORDER BY created_at DESC LIMIT 1",(rs,i)->rs.getBigDecimal(1),account);
            if(salaries.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Salary details not available");
            BigDecimal monthlySalary=salaries.get(0);
            BigDecimal currentBalance=db.queryForObject("SELECT balance FROM bank_accounts WHERE account_number=?",BigDecimal.class,account);
            if(monthlySalary.compareTo(new BigDecimal("20000"))<0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Minimum salary should be 20000");
            if(currentBalance.compareTo(new BigDecimal("5000"))<0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Minimum account balance should be 5000");
            if(principal.compareTo(monthlySalary.multiply(BigDecimal.valueOf(24)))>0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Requested loan exceeds eligibility (24 times monthly salary)");
            Integer duplicate=db.queryForObject("SELECT count(*) FROM banking_records WHERE record_type='LOAN' AND account_number=? AND upper(data->>'loanType')=? AND status IN ('SUBMITTED','UNDER_REVIEW','APPROVED')",Integer.class,account,loanType);
            if(duplicate!=null&&duplicate>0) throw new ResponseStatusException(HttpStatus.CONFLICT,"An active loan application already exists for this account and loan type");
            BigDecimal rate=rates.get(loanType);
            double monthlyRate=rate.doubleValue()/1200d;
            BigDecimal emi=BigDecimal.valueOf(principal.doubleValue()*monthlyRate*Math.pow(1+monthlyRate,months)/(Math.pow(1+monthlyRate,months)-1)).setScale(2,java.math.RoundingMode.HALF_UP);
            body.put("loanType",loanType);body.put("monthlySalary",monthlySalary);body.put("interestRate",rate);body.put("emi",emi);body.put("totalRepayment",emi.multiply(BigDecimal.valueOf(months)).setScale(2,java.math.RoundingMode.HALF_UP));
        }
        if(type.equals("FIXED_DEPOSIT")) {
            BigDecimal principal=amount(body);int months=Integer.parseInt(String.valueOf(body.getOrDefault("tenureMonths",0)));
            if(months<1||months>120)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"FD tenure must be 1-120 months");
            String payout=String.valueOf(body.getOrDefault("interestPayout","MATURITY")).toUpperCase(Locale.ROOT);
            if(!Set.of("MONTHLY","QUARTERLY","MATURITY").contains(payout))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid interest payout");
            BigDecimal rate=months<=12?new BigDecimal("6.5"):months<=24?new BigDecimal("6.75"):new BigDecimal("7.0");
            debitForProduct(account,principal,"FIXED_DEPOSIT_OPEN");
            BigDecimal maturity=principal.add(principal.multiply(rate).multiply(BigDecimal.valueOf(months)).divide(new BigDecimal("1200"),2,java.math.RoundingMode.HALF_UP));
            body.put("maturityAmount",maturity);body.put("maturityDate",LocalDate.now().plusMonths(months).toString());body.put("interestRate",rate);body.put("interestPayout",payout);
        }
        if(type.equals("RECURRING_DEPOSIT")) {
            BigDecimal monthly=amount(body.containsKey("monthlyAmount")?Map.of("amount",body.get("monthlyAmount")):Map.of());
            int months=Integer.parseInt(String.valueOf(body.getOrDefault("tenureMonths",0)));
            if(months<1||months>120)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"RD tenure must be 1-120 months");
            List<BigDecimal> available=db.query("SELECT balance FROM bank_accounts WHERE account_number=? AND status='ACTIVE'",(rs,i)->rs.getBigDecimal(1),account);
            if(available.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Active account not found");
            if(available.get(0).compareTo(monthly)<0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Insufficient balance");
            BigDecimal rate=months<=12?new BigDecimal("6.5"):months<=24?new BigDecimal("6.75"):months<=36?new BigDecimal("7.0"):months<=60?new BigDecimal("7.25"):new BigDecimal("7.5");
            BigDecimal invested=monthly.multiply(BigDecimal.valueOf(months));
            BigDecimal maturity=invested.add(invested.multiply(rate).divide(new BigDecimal("100"),2,java.math.RoundingMode.HALF_UP));
            body.put("monthlyAmount",monthly);body.put("maturityAmount",maturity);body.put("maturityDate",LocalDate.now().plusMonths(months).toString());
            body.put("startDate",LocalDate.now().toString());body.put("nextInstallmentDate",LocalDate.now().plusMonths(1).toString());
            body.put("installmentsPaid",0);body.put("totalInstallments",months);body.put("interestRate",rate);
        }
        if(type.equals("SALARY")) {
            BigDecimal salary=amount(Map.of("amount",body.getOrDefault("monthlySalary",0)));
            String salaryDate=String.valueOf(body.getOrDefault("salaryDate",LocalDate.now().toString()));
            Integer duplicate=db.queryForObject("SELECT count(*) FROM banking_records WHERE record_type='SALARY' AND account_number=? AND left(data->>'salaryDate',7)=left(?,7) AND status<>'DELETED'",Integer.class,account,salaryDate);
            if(duplicate!=null&&duplicate>0)throw new ResponseStatusException(HttpStatus.CONFLICT,"Salary already credited for this month");
            body.put("salaryDate",salaryDate);
            BigDecimal balance=creditForProduct(account,salary,"SALARY_CREDIT");
            body.put("status","CREDITED");body.put("transactionBalance",balance);
            List<String> tx=db.query("SELECT transaction_id::text FROM bank_transactions WHERE account_number=? AND transaction_type='SALARY_CREDIT' ORDER BY created_at DESC LIMIT 1",(rs,i)->rs.getString(1),account);if(!tx.isEmpty())body.put("transactionId",tx.get(0));
        }
        UUID id=UUID.randomUUID();
        body.put("id",id.toString());
        switch(type){
            case "LOAN" -> body.put("applicationId",id.toString());
            case "CARD" -> body.put("cardId",id.toString());
            case "FIXED_DEPOSIT","RECURRING_DEPOSIT" -> body.put("depositId",id.toString());
            case "BENEFICIARY" -> body.put("beneficiaryId",id.toString());
            case "SALARY" -> body.put("salaryId",id.toString());
            default -> { }
        }
        db.update("INSERT INTO banking_records(id,record_type,account_number,status,data) VALUES (?,?,?,?,?::jsonb)",id,type,account,status,encode(body));
        Map<String,Object> result=new LinkedHashMap<>(body);result.put("id",id.toString());result.put("status",type.equals("SALARY")?"CREDITED":status);result.put("message",type+" request created successfully");
        if(type.equals("SALARY")) {
            Map<String,Object> customer=getAccount(account);
            notifications.sendTransactionNotice(Objects.toString(customer.get("email"),""),Objects.toString(customer.get("FullName"),"Customer"),"SALARY_CREDIT",new BigDecimal(String.valueOf(body.get("monthlySalary"))),new BigDecimal(String.valueOf(body.get("transactionBalance"))),account,Objects.toString(body.get("transactionId"),id.toString()));
        }
        return result;
    }
    private void debitForProduct(String account,BigDecimal amount,String kind) {
        List<BigDecimal> rows=db.query("SELECT balance FROM bank_accounts WHERE account_number=? AND status='ACTIVE' FOR UPDATE",(rs,i)->rs.getBigDecimal(1),account);
        if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Active account not found");
        BigDecimal next=rows.get(0).subtract(amount);if(next.signum()<0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Insufficient balance");
        db.update("UPDATE bank_accounts SET balance=?,updated_at=now() WHERE account_number=?",next,account);
        db.update("INSERT INTO bank_transactions(account_number,transaction_type,amount,balance_after,remarks) VALUES (?,?,?,?,?)",account,kind,amount,next,kind);
    }
    private BigDecimal creditForProduct(String account,BigDecimal amount,String kind) {
        List<BigDecimal> rows=db.query("SELECT balance FROM bank_accounts WHERE account_number=? AND status='ACTIVE' FOR UPDATE",(rs,i)->rs.getBigDecimal(1),account);
        if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Active account not found");
        BigDecimal next=rows.get(0).add(amount);
        db.update("UPDATE bank_accounts SET balance=?,updated_at=now() WHERE account_number=?",next,account);
        db.update("INSERT INTO bank_transactions(account_number,transaction_type,amount,balance_after,remarks) VALUES (?,?,?,?,?)",account,kind,amount,next,kind);
        return next;
    }
    public List<Map<String,Object>> records(String type,String account) {
        if(!TYPES.contains(type)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Unsupported resource type");
        String sql="SELECT id,status,data,created_at FROM banking_records WHERE record_type=? AND status<>'DELETED' "+(account==null?"":"AND account_number=?")+" ORDER BY created_at DESC";
        return account==null ? db.query(sql,(rs,i)->{Map<String,Object> m=new LinkedHashMap<>(map(rs.getString("data")));m.put("id",rs.getObject("id").toString());m.put("status",rs.getString("status"));m.put("createdAt",rs.getTimestamp("created_at").toInstant().toString());return m;},type)
          : db.query(sql,(rs,i)->{Map<String,Object> m=new LinkedHashMap<>(map(rs.getString("data")));m.put("id",rs.getObject("id").toString());m.put("status",rs.getString("status"));m.put("createdAt",rs.getTimestamp("created_at").toInstant().toString());return m;},type,account);
    }
    public Map<String,Object> record(String type,String id) {
        if(!TYPES.contains(type)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Unsupported resource type");
        List<Map<String,Object>> rows=db.query("SELECT id,status,data,created_at FROM banking_records WHERE record_type=? AND id::text=?",(rs,i)->{Map<String,Object> m=new LinkedHashMap<>(map(rs.getString("data")));m.put("id",rs.getObject("id").toString());m.put("status",rs.getString("status"));m.put("createdAt",rs.getTimestamp("created_at").toInstant().toString());return m;},type,id);
        if(rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Record not found"); return rows.get(0);
    }
    public Map<String,Object> generateOtp(Map<String,Object> b) {
        String mobile=String.valueOf(b.getOrDefault("mobileNumber",""));
        String purpose=String.valueOf(b.getOrDefault("purpose","LOGIN")).toUpperCase(Locale.ROOT);
        if(!mobile.matches("\\d{10}")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"mobileNumber must contain 10 digits");
        if(!Set.of("LOGIN","ACCOUNT_CREATION","PASSWORD_RESET","MONEY_TRANSFER").contains(purpose))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Unsupported OTP purpose");
        List<Map<String,String>> customers=db.query("SELECT full_name,email FROM bank_accounts WHERE mobile_number=? AND status='ACTIVE'",
            (rs,i)->Map.of("name",rs.getString("full_name"),"email",rs.getString("email")),mobile);
        if(customers.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Invalid mobile number. Customer not found.");
        String otp=String.format("%06d",random.nextInt(1_000_000));
        String referenceId="OTP"+java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))+String.format("%03d",random.nextInt(1000));
        db.update("INSERT INTO otp_challenges(mobile_number,otp_hash,purpose,expires_at) VALUES (?,extensions.crypt(?,extensions.gen_salt('bf')),?,now()+interval '5 minutes')",mobile,otp,purpose);
        boolean emailSent=notifications.sendOtp(customers.get(0).get("email"),customers.get(0).get("name"),purpose,otp);
        return Map.of("status","SUCCESS","message",emailSent?"OTP sent successfully by email.":"OTP generated; email delivery is not configured or failed.","referenceId",referenceId,"emailStatus",emailSent?"SENT":"NOT_SENT","expiresInSeconds",300);
    }
    @Transactional
    public Map<String,Object> verifyOtp(Map<String,Object> b) {
        String mobile=String.valueOf(b.getOrDefault("mobileNumber",""));
        String otp=String.valueOf(b.getOrDefault("otp",""));
        if(!mobile.matches("\\d{10}")||!otp.matches("\\d{6}"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"A valid 10-digit mobile number and 6-digit OTP are required");
        List<Map<String,Object>> matches=db.query("SELECT id,status,expires_at FROM otp_challenges WHERE mobile_number=? AND otp_hash=extensions.crypt(?,otp_hash) ORDER BY created_at DESC LIMIT 1",
            (rs,i)->Map.of("id",rs.getObject("id"),"status",rs.getString("status"),"expiresAt",rs.getTimestamp("expires_at").toInstant()),mobile,otp);
        if(matches.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Invalid mobile number or OTP record not found");
        Map<String,Object> challenge=matches.get(0);
        if("VERIFIED".equals(challenge.get("status")))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"OTP is already verified");
        if(((java.time.Instant)challenge.get("expiresAt")).isBefore(java.time.Instant.now()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"OTP has expired. Please generate a new OTP");
        int changed=db.update("UPDATE otp_challenges SET status='VERIFIED',verified_at=now() WHERE id=? AND status='PENDING' AND expires_at>now()",challenge.get("id"));
        if(changed!=1) throw new ResponseStatusException(HttpStatus.CONFLICT,"OTP is no longer valid");
        return Map.of("status","SUCCESS","message","OTP verified successfully","verified",true);
    }
    public Map<String,Object> deleteRecord(String type,String id) {
        if(!TYPES.contains(type)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Unsupported resource type");
        int changed=db.update("UPDATE banking_records SET status='DELETED',updated_at=now() WHERE record_type=? AND id::text=? AND status<>'DELETED'",type,id);
        if(changed==0) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Record not found");
        return Map.of("message",type+" deleted successfully");
    }
    @Transactional
    public Map<String,Object> transfer(String mode,Map<String,Object> b) {
        String from=String.valueOf(b.get("fromAccount")); String to=String.valueOf(b.getOrDefault("beneficiaryAccount",""));
        if(to.isBlank() && b.get("upiId")!=null) { List<String> handles=db.query("SELECT account_number FROM bank_upi_handles WHERE lower(upi_id)=lower(?) AND status='ACTIVE'",(rs,i)->rs.getString(1),b.get("upiId").toString()); if(!handles.isEmpty()) to=handles.get(0); }
        if(to.isBlank() && b.get("beneficiaryId")!=null) {
          List<String> found=db.query("SELECT data->>'beneficiaryAccount' FROM banking_records WHERE record_type='BENEFICIARY' AND id::text=?",(rs,i)->rs.getString(1),b.get("beneficiaryId").toString());
          if(!found.isEmpty()) to=found.get(0);
        }
        if(to.isBlank()||from.equals(to)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Valid source and beneficiary accounts are required");
        BigDecimal a=amount(b);
        if("RTGS".equalsIgnoreCase(mode)&&a.compareTo(new BigDecimal("200000"))<0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Minimum RTGS transfer amount is INR 200,000");
        if(!"UPI".equalsIgnoreCase(mode)) {
            String ifsc=String.valueOf(b.getOrDefault("ifscCode","")).toUpperCase(Locale.ROOT);
            if(!ifsc.matches("^[A-Z]{4}0[A-Z0-9]{6}$"))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"A valid beneficiary IFSC code is required");
            List<String> savedIfsc=db.query("SELECT data->>'ifscCode' FROM banking_records WHERE record_type='BENEFICIARY' AND account_number=? AND data->>'beneficiaryAccount'=? AND status<>'DELETED' ORDER BY created_at DESC LIMIT 1",(rs,i)->rs.getString(1),from,to);
            if(!savedIfsc.isEmpty()&&!ifsc.equalsIgnoreCase(savedIfsc.get(0)))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"IFSC code does not match the saved beneficiary");
        }
        if("UPI".equalsIgnoreCase(mode)) {
            BigDecimal daily=db.queryForObject("SELECT COALESCE(SUM(amount),0) FROM bank_transactions WHERE account_number=? AND transaction_type LIKE '%TRANSFER_DEBIT' AND created_at::date=CURRENT_DATE",BigDecimal.class,from);
            if(daily.add(a).compareTo(new BigDecimal("100000"))>0)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Daily UPI transfer limit exceeded (INR 100,000)");
        }
        String clientReference=String.valueOf(b.getOrDefault("transactionId",b.getOrDefault("referenceId",""))).trim();
        if(!clientReference.isBlank()) {
            Integer duplicate=db.queryForObject("SELECT count(*) FROM bank_transactions WHERE reference_id=?",Integer.class,clientReference);
            if(duplicate!=null&&duplicate>0) throw new ResponseStatusException(HttpStatus.CONFLICT,"Duplicate transaction reference");
        }
        List<String> ordered=new ArrayList<>(List.of(from,to)); Collections.sort(ordered);
        Map<String,BigDecimal> balances=new HashMap<>();
        for(String n:ordered){List<BigDecimal> r=db.query("SELECT balance FROM bank_accounts WHERE account_number=? AND status='ACTIVE' FOR UPDATE",(rs,i)->rs.getBigDecimal(1),n);if(r.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Active transfer account not found");balances.put(n,r.get(0));}
        BigDecimal source=balances.get(from).subtract(a); if(source.signum()<0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Insufficient balance");
        BigDecimal target=balances.get(to).add(a);
        db.update("UPDATE bank_accounts SET balance=?,updated_at=now() WHERE account_number=?",source,from);
        db.update("UPDATE bank_accounts SET balance=?,updated_at=now() WHERE account_number=?",target,to);
        UUID id=UUID.randomUUID();
        String reference=clientReference.isBlank()?id.toString():clientReference;
        db.update("INSERT INTO bank_transactions(transaction_id,account_number,transaction_type,amount,balance_after,reference_id,remarks) VALUES (?,?,?,?,?,?,?)",id,from,mode+"_TRANSFER_DEBIT",a,source,reference,b.get("remarks"));
        db.update("INSERT INTO bank_transactions(account_number,transaction_type,amount,balance_after,reference_id,remarks) VALUES (?,?,?,?,?,?)",to,mode+"_TRANSFER_CREDIT",a,target,reference,b.get("remarks"));
        return Map.of("transactionId",id.toString(),"status","SUCCESS","amount",a,"timestamp",java.time.Instant.now().toString(),"message",mode+" demo transfer completed inside this application");
    }
}
package com.narsing.banking;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DuplicateKeyException;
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
    private final SecureRandom random = new SecureRandom();
    private static final Set<String> TYPES = Set.of("CARD","LOAN","FIXED_DEPOSIT","RECURRING_DEPOSIT","BENEFICIARY","MONEY_TRANSFER","SALARY");
    public BankingService(JdbcTemplate db, ObjectMapper json) { this.db = db; this.json = json; }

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
        String number=String.format("%012d",Math.abs(random.nextLong())%1_000_000_000_000L);
        try {
          db.update("INSERT INTO bank_accounts(account_number,full_name,date_of_birth,mobile_number,email,address,bank_name) VALUES (?,?,?,?,?,?,?)",
            number,body.get("FullName"),body.get("dateOfBirth")==null?null:LocalDate.parse(body.get("dateOfBirth").toString()),body.get("mobileNumber"),body.get("email"),body.get("address"),bank);
        } catch(DuplicateKeyException e) { throw new ResponseStatusException(HttpStatus.CONFLICT,"Account already exists"); }
        return Map.of("message","Account created successfully","accountNumber",number);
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
        return Map.of("accountNumber",n,"transactionId",id.toString(),"type",type,"amount",a,"balance",next,"timestamp",java.time.Instant.now().toString());
    }
    public List<Map<String,Object>> transactions(String n) {
        getAccount(n);
        return db.query("SELECT transaction_id,account_number,transaction_type,amount,balance_after,remarks,created_at FROM bank_transactions WHERE account_number=? ORDER BY created_at DESC",
          (rs,i)->Map.of("transactionId",rs.getObject(1).toString(),"accountNumber",rs.getString(2),"type",rs.getString(3),"amount",rs.getBigDecimal(4),"balance",rs.getBigDecimal(5),"remarks",Objects.toString(rs.getString(6),""),"timestamp",rs.getTimestamp(7).toInstant().toString()),n);
    }
    public Map<String,Object> createRecord(String type,Map<String,Object> body,String account) {
        if(!TYPES.contains(type)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Unsupported resource type");
        String status=type.equals("LOAN")?"SUBMITTED":type.equals("CARD")?"PENDING":"ACTIVE";
        UUID id=UUID.randomUUID();
        db.update("INSERT INTO banking_records(id,record_type,account_number,status,data) VALUES (?,?,?,?,?::jsonb)",id,type,account,status,encode(body));
        Map<String,Object> result=new LinkedHashMap<>(body); result.put("id",id.toString()); result.put("status",status); result.put("message",type+" request created successfully"); return result;
    }
    public List<Map<String,Object>> records(String type,String account) {
        if(!TYPES.contains(type)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Unsupported resource type");
        String sql="SELECT id,status,data,created_at FROM banking_records WHERE record_type=? "+(account==null?"":"AND account_number=?")+" ORDER BY created_at DESC";
        return account==null ? db.query(sql,(rs,i)->{Map<String,Object> m=new LinkedHashMap<>(map(rs.getString("data")));m.put("id",rs.getObject("id").toString());m.put("status",rs.getString("status"));m.put("createdAt",rs.getTimestamp("created_at").toInstant().toString());return m;},type)
          : db.query(sql,(rs,i)->{Map<String,Object> m=new LinkedHashMap<>(map(rs.getString("data")));m.put("id",rs.getObject("id").toString());m.put("status",rs.getString("status"));m.put("createdAt",rs.getTimestamp("created_at").toInstant().toString());return m;},type,account);
    }
    public Map<String,Object> record(String type,String id) {
        if(!TYPES.contains(type)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Unsupported resource type");
        List<Map<String,Object>> rows=db.query("SELECT id,status,data,created_at FROM banking_records WHERE record_type=? AND id::text=?",(rs,i)->{Map<String,Object> m=new LinkedHashMap<>(map(rs.getString("data")));m.put("id",rs.getObject("id").toString());m.put("status",rs.getString("status"));m.put("createdAt",rs.getTimestamp("created_at").toInstant().toString());return m;},type,id);
        if(rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Record not found"); return rows.get(0);
    }
    public Map<String,Object> generateOtp(Map<String,Object> b) {
        String mobile=String.valueOf(b.get("mobileNumber")); String purpose=String.valueOf(b.getOrDefault("purpose","LOGIN"));
        if(!mobile.matches("\\d{10,15}")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid mobile number");
        String otp=String.format("%06d",random.nextInt(1_000_000));
        // OTP is never returned from the public API. Integrate a verified SMS/email provider to deliver it.
        db.update("INSERT INTO otp_challenges(mobile_number,otp_hash,purpose,expires_at) VALUES (?,crypt(?,gen_salt('bf')),?,now()+interval '5 minutes')",mobile,otp,purpose);
        return Map.of("status","SUCCESS","message","OTP generated. Configure an SMS/email provider to deliver it.","expiresInSeconds",300);
    }
    public Map<String,Object> verifyOtp(Map<String,Object> b) {
        String mobile=String.valueOf(b.get("mobileNumber")), otp=String.valueOf(b.get("otp"));
        List<UUID> ids=db.query("SELECT id FROM otp_challenges WHERE mobile_number=? AND status='PENDING' AND expires_at>now() AND otp_hash=crypt(?,otp_hash) ORDER BY created_at DESC LIMIT 1 FOR UPDATE",(rs,i)->(UUID)rs.getObject(1),mobile,otp);
        if(ids.isEmpty()) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Invalid or expired OTP");
        db.update("UPDATE otp_challenges SET status='VERIFIED',verified_at=now() WHERE id=?",ids.get(0));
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
        if(to.isBlank() && b.get("beneficiaryId")!=null) {
          List<String> found=db.query("SELECT data->>'beneficiaryAccount' FROM banking_records WHERE record_type='BENEFICIARY' AND id::text=?",(rs,i)->rs.getString(1),b.get("beneficiaryId").toString());
          if(!found.isEmpty()) to=found.get(0);
        }
        if(to.isBlank()||from.equals(to)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Valid source and beneficiary accounts are required");
        BigDecimal a=amount(b);
        List<String> ordered=new ArrayList<>(List.of(from,to)); Collections.sort(ordered);
        Map<String,BigDecimal> balances=new HashMap<>();
        for(String n:ordered){List<BigDecimal> r=db.query("SELECT balance FROM bank_accounts WHERE account_number=? AND status='ACTIVE' FOR UPDATE",(rs,i)->rs.getBigDecimal(1),n);if(r.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Active transfer account not found");balances.put(n,r.get(0));}
        BigDecimal source=balances.get(from).subtract(a); if(source.signum()<0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Insufficient balance");
        BigDecimal target=balances.get(to).add(a);
        db.update("UPDATE bank_accounts SET balance=?,updated_at=now() WHERE account_number=?",source,from);
        db.update("UPDATE bank_accounts SET balance=?,updated_at=now() WHERE account_number=?",target,to);
        UUID id=UUID.randomUUID();
        db.update("INSERT INTO bank_transactions(transaction_id,account_number,transaction_type,amount,balance_after,reference_id,remarks) VALUES (?,?,?,?,?,?,?)",id,from,mode+"_TRANSFER_DEBIT",a,source,id.toString(),b.get("remarks"));
        db.update("INSERT INTO bank_transactions(account_number,transaction_type,amount,balance_after,reference_id,remarks) VALUES (?,?,?,?,?,?)",to,mode+"_TRANSFER_CREDIT",a,target,id.toString(),b.get("remarks"));
        return Map.of("transactionId",id.toString(),"status","SUCCESS","amount",a,"timestamp",java.time.Instant.now().toString(),"message",mode+" demo transfer completed inside this application");
    }
}
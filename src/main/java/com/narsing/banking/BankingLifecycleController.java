package com.narsing.banking;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.math.*;
import java.time.*;
import java.util.*;

/** Additional lifecycle and inquiry operations layered over the original MuleSoft API contract. */
@RestController
public class BankingLifecycleController {
  private final JdbcTemplate db;
  private final ObjectMapper mapper;
  public BankingLifecycleController(JdbcTemplate db,ObjectMapper mapper){this.db=db;this.mapper=mapper;}

  private Map<String,Object> read(String type,String id){
    List<Map<String,Object>> rows=db.query("SELECT id,status,data,account_number,created_at FROM banking_records WHERE record_type=? AND id::text=? AND status<>'DELETED'",
      (rs,i)->{Map<String,Object> m;try{m=mapper.readValue(rs.getString("data"),Map.class);}catch(Exception ex){throw new java.sql.SQLException("Invalid stored JSON",ex);}m.put("id",rs.getObject("id").toString());m.put("status",rs.getString("status"));m.put("accountNumber",rs.getString("account_number"));return m;},type,id);
    if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,type+" not found");return rows.get(0);
  }
  private BigDecimal money(Object v){try{BigDecimal n=new BigDecimal(String.valueOf(v));if(n.signum()<=0)throw new Exception();return n;}catch(Exception e){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"A positive amount is required");}}
  private BigDecimal emi(BigDecimal principal,double annualRate,int months){
    if(months<1||months>360)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Tenure must be between 1 and 360 months");
    double r=annualRate/1200d;if(r==0)return principal.divide(BigDecimal.valueOf(months),2,RoundingMode.HALF_UP);
    return BigDecimal.valueOf(principal.doubleValue()*r*Math.pow(1+r,months)/(Math.pow(1+r,months)-1)).setScale(2,RoundingMode.HALF_UP);
  }
  private void audit(String action,String type,String id,String account,Map<String,Object> details){
    try{db.update("INSERT INTO bank_audit_events(actor,action,resource_type,resource_id,account_number,details) VALUES ('API',?,?,?,?,?::jsonb)",action,type,id,account,mapper.writeValueAsString(details));}catch(Exception ignored){}
  }

  @PostMapping("/accounts/{accountNumber}/freeze") public Map<String,Object> freeze(@PathVariable String accountNumber){return accountStatus(accountNumber,"FROZEN");}
  @PostMapping("/accounts/{accountNumber}/unfreeze") public Map<String,Object> unfreeze(@PathVariable String accountNumber){return accountStatus(accountNumber,"ACTIVE");}
  @PostMapping("/accounts/{accountNumber}/activate") public Map<String,Object> activate(@PathVariable String accountNumber){return accountStatus(accountNumber,"ACTIVE");}
  @PostMapping("/accounts/{accountNumber}/deactivate") public Map<String,Object> deactivate(@PathVariable String accountNumber){return accountStatus(accountNumber,"INACTIVE");}
  @PostMapping("/accounts/{accountNumber}/close") @org.springframework.transaction.annotation.Transactional public Map<String,Object> close(@PathVariable String accountNumber){
    List<BigDecimal> b=db.query("SELECT balance FROM bank_accounts WHERE account_number=? FOR UPDATE",(rs,i)->rs.getBigDecimal(1),accountNumber);
    if(b.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Account not found");
    if(b.get(0).signum()!=0)throw new ResponseStatusException(HttpStatus.CONFLICT,"Account must have zero balance before closure");
    return accountStatus(accountNumber,"CLOSED");
  }
  private Map<String,Object> accountStatus(String n,String status){
    int c=db.update("UPDATE bank_accounts SET status=?,updated_at=now() WHERE account_number=? AND status<>'CLOSED'",status,n);
    if(c==0)throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Account not found or already closed");
    audit("ACCOUNT_"+status,"ACCOUNT",n,n,Map.of("status",status));return Map.of("accountNumber",n,"status",status,"message","Account status updated");
  }

  @GetMapping("/transactions/{transactionId}") public Map<String,Object> transaction(@PathVariable String transactionId){
    List<Map<String,Object>> rows=db.query("SELECT transaction_id,account_number,transaction_type,amount,balance_after,reference_id,remarks,created_at FROM bank_transactions WHERE transaction_id::text=? OR reference_id=? ORDER BY created_at DESC LIMIT 1",
      (rs,i)->Map.of("transactionId",rs.getString(1),"accountNumber",rs.getString(2),"type",rs.getString(3),"amount",rs.getBigDecimal(4),"balance",rs.getBigDecimal(5),"referenceId",Objects.toString(rs.getString(6),""),"remarks",Objects.toString(rs.getString(7),""),"timestamp",rs.getTimestamp(8).toInstant().toString()),transactionId,transactionId);
    if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Transaction not found");return rows.get(0);
  }
  @GetMapping("/statements") public List<Map<String,Object>> statement(@RequestParam String accountNumber,@RequestParam(required=false) LocalDate from,@RequestParam(required=false) LocalDate to,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="50") int size){
    if(page<0||size<1||size>200)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid page or size");
    return db.query("SELECT transaction_id,transaction_type,amount,balance_after,remarks,created_at FROM bank_transactions WHERE account_number=? AND (CAST(? AS date) IS NULL OR created_at>=CAST(? AS date)) AND (CAST(? AS date) IS NULL OR created_at<(CAST(? AS date)+interval '1 day')) ORDER BY created_at DESC LIMIT ? OFFSET ?",
      (rs,i)->Map.of("transactionId",rs.getObject(1).toString(),"type",rs.getString(2),"amount",rs.getBigDecimal(3),"balance",rs.getBigDecimal(4),"remarks",Objects.toString(rs.getString(5),""),"timestamp",rs.getTimestamp(6).toInstant().toString()),
      accountNumber,from,from,to,to,size,page*size);
  }

  @PostMapping("/loans/eligibility") public Map<String,Object> loanEligibility(@RequestBody Map<String,Object> b){
    BigDecimal income=money(b.get("annualIncome")),requested=money(b.get("loanAmount"));
    int months=Integer.parseInt(String.valueOf(b.getOrDefault("tenure",36)));
    BigDecimal rate=new BigDecimal(String.valueOf(b.getOrDefault("annualInterestRate",10.5)));
    BigDecimal installment=emi(requested,rate.doubleValue(),months);
    BigDecimal monthlyIncome=income.divide(BigDecimal.valueOf(12),2,RoundingMode.HALF_UP);
    boolean eligible=installment.compareTo(monthlyIncome.multiply(new BigDecimal("0.40")))<0;
    return Map.of("eligible",eligible,"requestedAmount",requested,"annualIncome",income,"interestRate",rate,"tenureMonths",months,"estimatedEmi",installment,"maxRecommendedEmi",monthlyIncome.multiply(new BigDecimal("0.40")),"message",eligible?"Meets the demo affordability rule":"Estimated EMI exceeds 40% of monthly income");
  }
  @GetMapping("/loans/{applicationId}/repayment-schedule") public List<Map<String,Object>> loanSchedule(@PathVariable String applicationId){
    Map<String,Object> loan=read("LOAN",applicationId);
    BigDecimal principal=money(loan.get("loanAmount"));int months=Integer.parseInt(String.valueOf(loan.get("tenure")));
    double rate=Double.parseDouble(String.valueOf(loan.getOrDefault("interestRate",10.5)));
    BigDecimal payment=emi(principal,rate,months),balance=principal;List<Map<String,Object>> schedule=new ArrayList<>();
    for(int m=1;m<=months;m++){BigDecimal interest=balance.multiply(BigDecimal.valueOf(rate/1200d)).setScale(2,RoundingMode.HALF_UP);BigDecimal principalPart=payment.subtract(interest).min(balance);balance=balance.subtract(principalPart);schedule.add(Map.of("installment",m,"emi",payment,"principal",principalPart,"interest",interest,"remainingPrincipal",balance.max(BigDecimal.ZERO)));}
    return schedule;
  }
  @PostMapping("/loans/{applicationId}/repayments") public Map<String,Object> loanRepayment(@PathVariable String applicationId,@RequestBody Map<String,Object> body){
    Map<String,Object> loan=read("LOAN",applicationId);BigDecimal amount=money(body.get("amount"));
    String account=String.valueOf(loan.get("accountNumber"));
    db.update("INSERT INTO banking_records(record_type,account_number,status,data) VALUES ('LOAN_REPAYMENT',?,'PAID',?::jsonb)",account,toJson(Map.of("applicationId",applicationId,"amount",amount,"paidAt",Instant.now().toString())));
    audit("LOAN_REPAYMENT","LOAN",applicationId,account,Map.of("amount",amount));return Map.of("applicationId",applicationId,"amountPaid",amount,"status","PAID","message","Demo repayment recorded; connect a real loan ledger before production");
  }
  private String toJson(Object o){try{return mapper.writeValueAsString(o);}catch(Exception e){throw new IllegalArgumentException("Invalid JSON");}}

  @PostMapping("/cards/{cardId}/block") public Map<String,Object> blockCard(@PathVariable String cardId){return cardStatus(cardId,"BLOCKED");}
  @PostMapping("/cards/{cardId}/unblock") public Map<String,Object> unblockCard(@PathVariable String cardId){return cardStatus(cardId,"ACTIVE");}
  @PostMapping("/cards/{cardId}/activate") public Map<String,Object> activateCard(@PathVariable String cardId){return cardStatus(cardId,"ACTIVE");}
  private Map<String,Object> cardStatus(String id,String status){
    Map<String,Object> card=read("CARD",id);db.update("UPDATE banking_records SET status=?,updated_at=now() WHERE record_type='CARD' AND id::text=?",status,id);
    audit("CARD_"+status,"CARD",id,String.valueOf(card.get("accountNumber")),Map.of("status",status));return Map.of("cardId",id,"status",status,"message","Card status updated");
  }
  @PostMapping("/fixed-deposits/{depositId}/close") public Map<String,Object> closeFd(@PathVariable String depositId){return closeDeposit("FIXED_DEPOSIT",depositId);}
  @PostMapping("/recurring-deposits/{depositId}/close") public Map<String,Object> closeRd(@PathVariable String depositId){return closeDeposit("RECURRING_DEPOSIT",depositId);}
  private Map<String,Object> closeDeposit(String type,String id){Map<String,Object> d=read(type,id);db.update("UPDATE banking_records SET status='CLOSED',updated_at=now() WHERE record_type=? AND id::text=?",type,id);audit("DEPOSIT_CLOSED",type,id,String.valueOf(d.get("accountNumber")),Map.of());return Map.of("depositId",id,"status","CLOSED","message","Deposit closed in demo ledger; settlement calculation must be reviewed before production");}

  @PostMapping("/upi/handles") public Map<String,Object> registerUpi(@RequestBody Map<String,Object> body){
    String account=String.valueOf(body.getOrDefault("accountNumber",""));
    String upi=String.valueOf(body.getOrDefault("upiId","")).trim().toLowerCase(Locale.ROOT);
    if(!upi.matches("^[a-z0-9._-]{2,}@[a-z0-9.-]{2,}$"))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid UPI ID");
    List<String> existing=db.query("SELECT account_number FROM bank_accounts WHERE account_number=? AND status='ACTIVE'",(rs,i)->rs.getString(1),account);
    if(existing.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Active account not found");
    try{db.update("INSERT INTO bank_upi_handles(account_number,upi_id) VALUES (?,?)",account,upi);}
    catch(org.springframework.dao.DuplicateKeyException ex){throw new ResponseStatusException(HttpStatus.CONFLICT,"UPI ID is already registered");}
    return Map.of("accountNumber",account,"upiId",upi,"status","ACTIVE","message","UPI handle registered");
  }
  @GetMapping("/upi/handles") public List<Map<String,Object>> upiHandles(@RequestParam String accountNumber){
    return db.query("SELECT id,upi_id,status,created_at FROM bank_upi_handles WHERE account_number=? ORDER BY created_at DESC",
      (rs,i)->Map.of("id",rs.getObject(1).toString(),"upiId",rs.getString(2),"status",rs.getString(3),"createdAt",rs.getTimestamp(4).toInstant().toString()),accountNumber);
  }
  @DeleteMapping("/upi/handles/{id}") public Map<String,Object> deleteUpi(@PathVariable String id){
    int n=db.update("UPDATE bank_upi_handles SET status='INACTIVE' WHERE id::text=? AND status='ACTIVE'",id);
    if(n==0)throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Active UPI handle not found");
    return Map.of("message","UPI handle deactivated");
  }
}

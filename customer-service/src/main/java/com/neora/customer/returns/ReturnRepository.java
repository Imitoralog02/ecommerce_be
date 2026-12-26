package com.neora.customer.returns;

import com.neora.shared.error.ConflictException;
import com.neora.shared.error.NotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;
import static com.neora.customer.returns.ReturnResponse.Status.*;

@Repository
public class ReturnRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    public ReturnRepository(JdbcTemplate jdbc,ObjectMapper mapper) { this.jdbc=jdbc;this.mapper=mapper; }
    private void lockOwner(String user) {
        jdbc.update("INSERT INTO customer.customer_users(user_id) VALUES (?) ON CONFLICT DO NOTHING",user);
        jdbc.queryForObject("SELECT user_id FROM customer.customer_users WHERE user_id=? FOR UPDATE",String.class,user);
    }
    public Optional<ReturnResponse> replay(String user,UUID key,ReturnRequest request) {
        var ids=jdbc.query("SELECT id,submission=?::jsonb AS same FROM aftersale.requests WHERE user_id=? AND request_key=?",(rs,n)-> {
            if(!rs.getBoolean("same")) throw new ConflictException("Mã gửi yêu cầu đã được dùng cho nội dung khác. Vui lòng tải lại yêu cầu");
            return rs.getObject("id",UUID.class);
        },mapper.writeValueAsString(request),user,key);
        return ids.isEmpty()?Optional.empty():Optional.of(get(user,ids.getFirst()));
    }
    public int used(String user,String order,String product,String size,String color) {
        return jdbc.queryForObject("""
                SELECT COALESCE(sum(i.quantity),0) FROM aftersale.items i JOIN aftersale.requests r ON r.id=i.request_id
                WHERE r.user_id=? AND r.order_id=? AND i.product_id=? AND i.selected_size=? AND i.selected_color=?
                AND r.status NOT IN ('REJECTED','CANCELLED')
                """,Integer.class,user,order,product,size,color);
    }
    @Transactional
    public ReturnResponse create(String user,UUID key,ReturnRequest request,List<OrderReturnClient.Item> purchased,List<ReturnResponse.Item> items,BigDecimal cap) {
        lockOwner(user);
        var existing=replay(user,key,request); if(existing.isPresent()) return existing.get();
        for(var item:items) {
            int quantity=purchased.stream().filter(i->i.productId().equals(item.productId()) && i.selectedSize().equals(item.selectedSize()) && i.selectedColor().equals(item.selectedColor()))
                    .findFirst().orElseThrow().quantity();
            if(item.quantity()+used(user,request.orderId(),item.productId(),item.selectedSize(),item.selectedColor())>quantity)
                throw new ConflictException("Sản phẩm đã có yêu cầu đổi trả. Vui lòng kiểm tra lịch sử yêu cầu");
        }
        var photos=new ArrayList<byte[]>();
        for(UUID source:request.images()) {
            var bytes=jdbc.query("SELECT payload FROM media.images WHERE id=? AND user_id=? AND purpose IN ('RETURN_EVIDENCE','ATTACHMENT') FOR SHARE",
                    (rs,n)->rs.getBytes(1),source,user);
            if(bytes.isEmpty()) throw new NotFoundException("Ảnh minh chứng không còn trong kho hoặc không thuộc tài khoản của bạn");
            photos.add(bytes.getFirst());
        }
        UUID id=UUID.randomUUID();
        jdbc.update("""
                INSERT INTO aftersale.requests(id,user_id,request_key,submission,order_id,reason,solution,note,status,max_refund_amount)
                VALUES (?,?,?,?::jsonb,?,?,?,?,'SUBMITTED',?)
                """,id,user,key,mapper.writeValueAsString(request),request.orderId(),request.reason().name(),request.solution().name(),request.note(),cap);
        for(int index=0;index<items.size();index++) {
            var i=items.get(index);
            jdbc.update("INSERT INTO aftersale.items(request_id,position,product_id,title,selected_size,selected_color,quantity,target_size) VALUES (?,?,?,?,?,?,?,?)",
                    id,index,i.productId(),i.title(),i.selectedSize(),i.selectedColor(),i.quantity(),i.targetSize());
        }
        for(int index=0;index<photos.size();index++) jdbc.update("INSERT INTO aftersale.evidence(id,request_id,position,payload) VALUES (?,?,?,?)",UUID.randomUUID(),id,index,photos.get(index));
        event(id,SUBMITTED,"Đã tiếp nhận yêu cầu",user);
        return get(user,id);
    }
    private ReturnResponse map(ResultSet rs) throws SQLException {
        UUID id=rs.getObject("id",UUID.class);
        var items=jdbc.query("SELECT * FROM aftersale.items WHERE request_id=? ORDER BY position",(r,n)->new ReturnResponse.Item(r.getString("product_id"),r.getString("title"),r.getString("selected_size"),r.getString("selected_color"),r.getInt("quantity"),r.getString("target_size")),id);
        var photos=jdbc.query("SELECT id FROM aftersale.evidence WHERE request_id=? ORDER BY position",(r,n)->r.getString(1),id);
        var events=jdbc.query("SELECT * FROM aftersale.events WHERE request_id=? ORDER BY sequence",(r,n)->new ReturnResponse.Event(r.getInt("sequence"),ReturnResponse.Status.valueOf(r.getString("status")),r.getString("note"),r.getTimestamp("created_at").toInstant()),id);
        return new ReturnResponse(id.toString(),rs.getString("order_id"),ReturnRequest.Reason.valueOf(rs.getString("reason")),ReturnRequest.Solution.valueOf(rs.getString("solution")),rs.getString("note"),ReturnResponse.Status.valueOf(rs.getString("status")),rs.getBigDecimal("max_refund_amount"),rs.getBigDecimal("refund_amount"),rs.getString("resolution_reference"),rs.getTimestamp("created_at").toInstant(),rs.getTimestamp("updated_at").toInstant(),items,photos,events);
    }
    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public ReturnResponse get(String user,UUID id) {
        return jdbc.query("SELECT * FROM aftersale.requests WHERE id=? AND user_id=?",(rs,n)->map(rs),id,user).stream().findFirst().orElseThrow(this::missing);
    }
    public String owner(UUID id) { return jdbc.query("SELECT user_id FROM aftersale.requests WHERE id=?",(rs,n)->rs.getString(1),id).stream().findFirst().orElseThrow(this::missing); }
    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public ReturnResponse.Page list(String user,String order,int page,int size) {
        return list(user,order,page,size,com.neora.shared.admin.ReportDataScope.ALL);
    }
    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public ReturnResponse.Page list(String user,String order,int page,int size,com.neora.shared.admin.ReportDataScope dataScope) {
        int safePage=Math.max(0,page),safeSize=Math.clamp(size,1,50);
        String condition=user==null?" WHERE true":" WHERE user_id=?";
        condition+=" AND "+dataScope.predicate("aftersale.requests.user_id");
        var args=new ArrayList<Object>();if(user!=null) args.add(user);
        if(order!=null) { condition+=" AND order_id=?"; args.add(order); }
        long count=jdbc.queryForObject("SELECT count(*) FROM aftersale.requests"+condition,Long.class,args.toArray());
        args.add(safeSize);args.add((long)safePage*safeSize);
        var rows=jdbc.query("SELECT * FROM aftersale.requests"+condition+" ORDER BY created_at DESC,id LIMIT ? OFFSET ?",(rs,n)->map(rs),args.toArray());
        return new ReturnResponse.Page(rows,safePage,safeSize,count,count==0?0:(int)((count+safeSize-1)/safeSize));
    }
    private void event(UUID id,ReturnResponse.Status status,String note,String actor) {
        jdbc.update("INSERT INTO aftersale.events(id,request_id,sequence,status,note,actor_id) SELECT ?,?,COALESCE(max(sequence),0)+1,?,?,? FROM aftersale.events WHERE request_id=?",
                UUID.randomUUID(),id,status.name(),note,actor,id);
    }
    @Transactional
    public ReturnResponse cancel(String user,UUID id) {
        lockOwner(user);
        String status=jdbc.query("SELECT status FROM aftersale.requests WHERE id=? AND user_id=? FOR UPDATE",(rs,n)->rs.getString(1),id,user).stream().findFirst().orElseThrow(this::missing);
        if(status.equals("CANCELLED")) return get(user,id);
        if(!status.equals("SUBMITTED")) throw new ConflictException("Chỉ có thể hủy yêu cầu đang chờ duyệt");
        jdbc.update("UPDATE aftersale.requests SET status='CANCELLED',updated_at=CURRENT_TIMESTAMP WHERE id=?",id);
        event(id,CANCELLED,"Khách hàng hủy yêu cầu",user); return get(user,id);
    }
    @Transactional
    public ReturnResponse advance(UUID id,String actor,ReturnController.StatusUpdate update) {
        String user=owner(id);lockOwner(user);
        jdbc.queryForObject("SELECT id FROM aftersale.requests WHERE id=? FOR UPDATE",UUID.class,id);
        var current=get(user,id); var next=update.status();
        String note=update.note().trim(),reference=update.reference()==null?null:update.reference().trim();
        if(note.length()<3) throw invalid("Vui lòng ghi rõ nội dung xử lý");
        if(next==REFUND_RECORDED && (current.solution()!=ReturnRequest.Solution.REFUND || update.amount()==null || update.amount().signum()<=0 || update.amount().compareTo(current.maxRefundAmount())>0 || reference==null || reference.isBlank()))
            throw invalid("Cần số tiền hợp lệ và mã giao dịch hoàn tiền đã thực hiện");
        if(next==EXCHANGE_SHIPPED && (current.solution()!=ReturnRequest.Solution.EXCHANGE || reference==null || reference.isBlank())) throw invalid("Cần mã vận đơn hàng đổi");
        if(next!=REFUND_RECORDED && update.amount()!=null) throw invalid("Chỉ ghi nhận số tiền ở bước hoàn tiền");
        if(next!=REFUND_RECORDED && next!=EXCHANGE_SHIPPED && reference!=null && !reference.isBlank()) throw invalid("Bước xử lý này không nhận mã giao dịch hoặc vận đơn");
        if(current.status()==next) {
            var last=current.events().getLast();
            boolean same=last.note().equals(note);
            if(next==REFUND_RECORDED) same &= current.refundAmount().compareTo(update.amount())==0;
            if(next==REFUND_RECORDED || next==EXCHANGE_SHIPPED) same &= Objects.equals(current.resolutionReference(),reference);
            if(same) return current;
            throw new ConflictException("Bước xử lý đã được ghi nhận với nội dung khác");
        }
        boolean allowed=switch(current.status()) {
            case SUBMITTED -> next==APPROVED || next==REJECTED;
            case APPROVED -> next==RETURN_IN_TRANSIT;
            case RETURN_IN_TRANSIT -> next==RECEIVED;
            case RECEIVED -> current.solution()==ReturnRequest.Solution.REFUND ? next==REFUND_RECORDED : next==EXCHANGE_SHIPPED;
            case EXCHANGE_SHIPPED -> next==COMPLETED;
            default -> false;
        };
        if(!allowed) throw new ConflictException("Không thể chuyển sang trạng thái xử lý này");
        jdbc.update("UPDATE aftersale.requests SET status=?,updated_at=CURRENT_TIMESTAMP,refund_amount=COALESCE(?,refund_amount),resolution_reference=COALESCE(?,resolution_reference) WHERE id=?",
                next.name(),update.amount(),reference==null || reference.isBlank()?null:reference,id);
        event(id,next,note,actor);return get(user,id);
    }
    public byte[] image(String user,UUID request,UUID image) {
        return jdbc.query("SELECT e.payload FROM aftersale.evidence e JOIN aftersale.requests r ON r.id=e.request_id WHERE r.id=? AND r.user_id=? AND e.id=?",
                (rs,n)->rs.getBytes(1),request,user,image).stream().findFirst().orElseThrow(this::missing);
    }
    private NotFoundException missing() { return new NotFoundException("Không tìm thấy yêu cầu đổi trả của bạn"); }
    private ReturnException invalid(String message) { return new ReturnException(HttpStatus.BAD_REQUEST,message); }
}

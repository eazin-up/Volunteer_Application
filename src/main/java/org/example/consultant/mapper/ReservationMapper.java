package org.example.consultant.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Result;
import org.apache.ibatis.annotations.Select;
import org.example.consultant.pojo.Reservation;

@Mapper
public interface ReservationMapper {

//    1.用于添加预约信息
    @Insert("insert into reservation(name,gender,phone,communication_time,province,estimated_score) values(#{name},#{gender},#{phone},#{communicationTime},#{province},#{estimatedScore})")
    void insert(Reservation reservation);
//    2.根据手机号添加预约信息
    @Select("select * from reservation where phone=#{phone}")
    Reservation findByPhone(String phone);
}
